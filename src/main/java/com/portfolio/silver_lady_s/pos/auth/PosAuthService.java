package com.portfolio.silver_lady_s.pos.auth;

import com.portfolio.silver_lady_s.exception.TooManyRequestsException;
import com.portfolio.silver_lady_s.exception.UnauthorizedException;
import com.portfolio.silver_lady_s.pos.auth.PosAuthDtos.TokenResponse;
import com.portfolio.silver_lady_s.pos.auth.PosAuthDtos.UserDto;
import com.portfolio.silver_lady_s.pos.common.PosAuditRepository;
import com.portfolio.silver_lady_s.security.JwtService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Kassa xodimlari kirishi.
 * <ul>
 *   <li>Parol xatolari: {@code maxFailures} marta ketma-ket xato → {@code lockMinutes} daqiqa blok. Hisob bazada, qator qulfi
 *       bilan — parallel urinishlar sanoqni yo'qotmaydi. Xato urinish qayd etilgach javob beriladi (tranzaksiya
 *       istisno tufayli qaytib ketmasligi uchun natija tashqarida istisnoga aylantiriladi).</li>
 *   <li>Refresh token har safar almashadi; ishlatilgan token qayta kelsa, o'sha kompyuterning barcha tokenlari bekor qilinadi.
 *       Parallel yangilash poygasi uchun {@value #REUSE_GRACE_SECONDS} soniyalik yumshatish bor.</li>
 *   <li>Mavjud bo'lmagan login, noto'g'ri parol va faolsiz akkaunt uchun javob bir xil.</li>
 * </ul>
 */
@Service
@Slf4j
public class PosAuthService {

    static final int REUSE_GRACE_SECONDS = 10;
    private static final String INVALID_CREDENTIALS = "Login yoki parol noto'g'ri";
    private static final String LOCKED_MESSAGE = "Juda ko'p xato urinish. Birozdan keyin qayta urinib ko'ring";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final PosUserRepository users;
    private final PosRefreshTokenRepository tokens;
    private final PosAuditRepository audit;
    private final PosPasswordHasher hasher;
    private final JwtService jwt;
    private final TransactionTemplate tx;
    private final int maxFailures;
    private final int lockMinutes;
    private final int accessMinutes;
    private final int refreshDays;

    public PosAuthService(PosUserRepository users, PosRefreshTokenRepository tokens, PosAuditRepository audit,
                          PosPasswordHasher hasher, JwtService jwt, PlatformTransactionManager txManager,
                          @Value("${app.pos.max-failed-logins:5}") int maxFailures,
                          @Value("${app.pos.lock-minutes:5}") int lockMinutes,
                          @Value("${app.pos.access-token-minutes:30}") int accessMinutes,
                          @Value("${app.pos.refresh-token-days:30}") int refreshDays) {
        this.users = users;
        this.tokens = tokens;
        this.audit = audit;
        this.hasher = hasher;
        this.jwt = jwt;
        this.tx = new TransactionTemplate(txManager);
        this.maxFailures = maxFailures;
        this.lockMinutes = lockMinutes;
        this.accessMinutes = accessMinutes;
        this.refreshDays = refreshDays;
    }

    // ── kirish ────────────────────────────────────────────────────────────────────────────────────────────────────
    private sealed interface LoginOutcome {
        record Success(TokenResponse response) implements LoginOutcome { }
        record Invalid() implements LoginOutcome { }
        record Locked() implements LoginOutcome { }
        record DeviceRevoked() implements LoginOutcome { }
    }

    public TokenResponse login(PosAuthDtos.LoginRequest req, String clientIp) {
        String username = req.username().trim();
        LoginOutcome outcome = tx.execute(status -> attemptLogin(username, req, clientIp));
        if (outcome instanceof LoginOutcome.Success s) return s.response();
        if (outcome instanceof LoginOutcome.Locked) throw new TooManyRequestsException(LOCKED_MESSAGE);
        if (outcome instanceof LoginOutcome.DeviceRevoked) throw new AccessDeniedException("Bu kompyuter bloklangan");
        throw new UnauthorizedException(INVALID_CREDENTIALS);
    }

    private LoginOutcome attemptLogin(String username, PosAuthDtos.LoginRequest req, String ip) {
        PosUser user = users.findByUsernameForUpdate(username).orElse(null);
        if (user == null) {
            hasher.spendTimeLikeAMismatch(req.password());
            audit.log(null, "POS_LOGIN_FAILED", "pos_user", null, "username=" + shorten(username) + ", ip=" + ip);
            return new LoginOutcome.Invalid();
        }
        if (user.locked()) {
            audit.log(user.id(), "POS_LOGIN_BLOCKED", "pos_user", user.id(), "ip=" + ip);
            return new LoginOutcome.Locked();
        }
        boolean passwordOk = hasher.matches(req.password(), user.passwordHash());
        if (!passwordOk || !user.active()) {
            if (!user.active()) {
                audit.log(user.id(), "POS_LOGIN_FAILED", "pos_user", user.id(), "faolsiz akkaunt, ip=" + ip);
                return new LoginOutcome.Invalid();
            }
            boolean nowLocked = users.recordFailure(user.id(), maxFailures, lockMinutes);
            audit.log(user.id(), nowLocked ? "POS_LOGIN_LOCKED" : "POS_LOGIN_FAILED", "pos_user", user.id(), "ip=" + ip);
            return nowLocked ? new LoginOutcome.Locked() : new LoginOutcome.Invalid();
        }
        if (req.deviceId() != null && tokens.touchDevice(req.deviceId(), req.deviceName())) {
            audit.log(user.id(), "POS_LOGIN_DEVICE_REVOKED", "pos_device", null, "device=" + req.deviceId() + ", ip=" + ip);
            return new LoginOutcome.DeviceRevoked();
        }
        users.recordSuccess(user.id());
        TokenResponse response = issueTokens(user, req.deviceId());
        audit.log(user.id(), "POS_LOGIN", "pos_user", user.id(),
                "ip=" + ip + (req.deviceId() == null ? "" : ", device=" + req.deviceId()));
        return new LoginOutcome.Success(response);
    }

    // ── tokenni yangilash ─────────────────────────────────────────────────────────────────────────────────────────
    private sealed interface RefreshOutcome {
        record Success(TokenResponse response) implements RefreshOutcome { }
        record Rejected(String reason) implements RefreshOutcome { }
    }

    public TokenResponse refresh(String refreshToken) {
        RefreshOutcome outcome = tx.execute(status -> attemptRefresh(refreshToken));
        if (outcome instanceof RefreshOutcome.Success s) return s.response();
        throw new UnauthorizedException(((RefreshOutcome.Rejected) outcome).reason());
    }

    private RefreshOutcome attemptRefresh(String refreshToken) {
        var stored = tokens.findByHashForUpdate(sha256(refreshToken), REUSE_GRACE_SECONDS).orElse(null);
        if (stored == null) {
            return new RefreshOutcome.Rejected("Yaroqsiz token");
        }
        if (stored.revoked()) {
            if (stored.revokedRecently()) {
                // Parallel so'rov poygasi yoki javob yo'qolib, klient qayta urindi — hammasini bekor qilmaymiz
                return new RefreshOutcome.Rejected("Token allaqachon ishlatilgan");
            }
            int revoked = tokens.revokeActive(stored.userId(), stored.deviceId());
            audit.log(stored.userId(), "POS_TOKEN_REUSE", "pos_user", stored.userId(),
                    "device=" + stored.deviceId() + ", bekor qilindi=" + revoked);
            log.warn("POS refresh token qayta ishlatildi: user={} device={}", stored.userId(), stored.deviceId());
            return new RefreshOutcome.Rejected("Token allaqachon ishlatilgan. Qayta kiring");
        }
        if (stored.expired()) {
            tokens.revoke(stored.id());
            return new RefreshOutcome.Rejected("Token muddati tugagan. Qayta kiring");
        }
        PosUser user = users.findById(stored.userId()).orElse(null);
        if (user == null || !user.active()) {
            tokens.revokeActive(stored.userId(), null);
            return new RefreshOutcome.Rejected("Akkaunt faol emas");
        }
        tokens.revoke(stored.id());
        return new RefreshOutcome.Success(issueTokens(user, stored.deviceId()));
    }

    // ── chiqish ───────────────────────────────────────────────────────────────────────────────────────────────────
    public void logout(String refreshToken) {
        tx.executeWithoutResult(status ->
                tokens.findByHashForUpdate(sha256(refreshToken), REUSE_GRACE_SECONDS).ifPresent(t -> {
                    tokens.revoke(t.id());
                    audit.log(t.userId(), "POS_LOGOUT", "pos_user", t.userId(), null);
                }));
    }

    public void logoutAll(long userId) {
        tx.executeWithoutResult(status -> {
            int n = tokens.revokeActive(userId, null);
            audit.log(userId, "POS_LOGOUT_ALL", "pos_user", userId, "sessiyalar=" + n);
        });
    }

    public UserDto me(long userId) {
        PosUser user = users.findById(userId).filter(PosUser::active)
                .orElseThrow(() -> new UnauthorizedException("Akkaunt faol emas"));
        return UserDto.of(user);
    }

    // ── yordamchilar ──────────────────────────────────────────────────────────────────────────────────────────────
    private TokenResponse issueTokens(PosUser user, UUID deviceId) {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        tokens.insert(user.id(), sha256(refreshToken), deviceId, refreshDays);
        String access = jwt.generatePosAccessToken(user.id(), user.username(), user.role().jwtRole(), accessMinutes);
        return new TokenResponse(access, refreshToken, accessMinutes * 60L, UserDto.of(user));
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String shorten(String value) {
        return value.length() <= 64 ? value : value.substring(0, 64);
    }
}
