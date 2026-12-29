package com.portfolio.silver_lady_s.pos.user;

import com.portfolio.silver_lady_s.exception.BadRequestException;
import com.portfolio.silver_lady_s.exception.ConflictException;
import com.portfolio.silver_lady_s.exception.NotFoundException;
import com.portfolio.silver_lady_s.exception.TooManyRequestsException;
import com.portfolio.silver_lady_s.pos.auth.PosActors;
import com.portfolio.silver_lady_s.pos.auth.PosPasswordHasher;
import com.portfolio.silver_lady_s.pos.auth.PosRefreshTokenRepository;
import com.portfolio.silver_lady_s.pos.auth.PosRole;
import com.portfolio.silver_lady_s.pos.auth.PosUser;
import com.portfolio.silver_lady_s.pos.auth.PosUserRepository;
import com.portfolio.silver_lady_s.pos.common.PosAuditRepository;
import com.portfolio.silver_lady_s.pos.user.PosUserDtos.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Kassir akkauntlari (kassa dasturidagi UserService + parol almashtirish, u yerda yo'q edi). Faqat super-admin; o'z parolini har kim.
 * Faolsizlantirish yoki parol almashtirishda o'sha xodimning barcha refresh tokenlari bekor qilinadi (access token ham
 * har so'rovda bazadan tekshiriladi, shuning uchun darhol kuchga kiradi).
 */
@Service
public class PosUserService {

    static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_BYTES = 72;                   // BCrypt chegarasi
    private static final Pattern USERNAME = Pattern.compile("[a-z0-9._-]{3,32}");

    private final PosActors actors;
    private final PosUserRepository users;
    private final PosRefreshTokenRepository tokens;
    private final PosAuditRepository audit;
    private final PosPasswordHasher hasher;
    private final TransactionTemplate tx;
    private final int maxFailures;
    private final int lockMinutes;

    public PosUserService(PosActors actors, PosUserRepository users, PosRefreshTokenRepository tokens, PosAuditRepository audit,
                          PosPasswordHasher hasher, PlatformTransactionManager txManager,
                          @Value("${app.pos.max-failed-logins:5}") int maxFailures,
                          @Value("${app.pos.lock-minutes:5}") int lockMinutes) {
        this.actors = actors;
        this.users = users;
        this.tokens = tokens;
        this.audit = audit;
        this.hasher = hasher;
        this.tx = new TransactionTemplate(txManager);
        this.maxFailures = maxFailures;
        this.lockMinutes = lockMinutes;
    }

    @Transactional(readOnly = true)
    public List<UserView> list(long actorId) {
        actors.admin(actorId);
        return users.findAll().stream().map(PosUserService::view).toList();
    }

    public UserView create(long actorId, CreateUserRequest req) {
        actors.admin(actorId);
        String login = requireUsername(req.username());
        String name = requireFullName(req.fullName());
        requirePassword(req.password());
        int discount = req.maxDiscountPercent() == null ? 0 : req.maxDiscountPercent();
        String hash = hasher.hash(req.password());        // BCrypt sekin — tranzaksiyadan tashqarida

        return tx.execute(s -> {
            if (users.existsByUsername(login)) throw new ConflictException("Bu login band");
            long id;
            try {
                id = users.create(login, hash, name, PosRole.CASHIER, discount, actorId);
            } catch (DataIntegrityViolationException e) {     // parallel bir xil login
                throw new ConflictException("Bu login band");
            }
            audit.log(actorId, "CASHIER_CREATED", "user", id, "username=" + login);
            return view(users.findById(id).orElseThrow());
        });
    }

    @Transactional
    public UserView update(long actorId, long id, UpdateUserRequest req) {
        actors.admin(actorId);
        PosUser target = users.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Foydalanuvchi topilmadi"));

        if (req.fullName() != null) {
            users.updateFullName(id, requireFullName(req.fullName()));
            audit.log(actorId, "USER_RENAMED", "user", id, null);
        }
        if (req.maxDiscountPercent() != null) {
            if (target.role() != PosRole.CASHIER) throw new BadRequestException("Chegirma limiti faqat kassirlar uchun belgilanadi");
            users.updateMaxDiscountPercent(id, req.maxDiscountPercent());
            audit.log(actorId, "CASHIER_DISCOUNT_LIMIT_CHANGED", "user", id, target.maxDiscountPercent() + "% -> " + req.maxDiscountPercent() + "%");
        }
        if (req.active() != null && req.active() != target.active()) {
            // Super-admin bu yerdan o'chirilmaydi — tizim boshqaruvchisiz qolmasligi uchun
            if (target.role() != PosRole.CASHIER) throw new BadRequestException("Faqat kassir akkauntini faolsizlantirish mumkin");
            users.setActive(id, req.active());
            if (!req.active()) tokens.revokeActive(id, null);
            audit.log(actorId, req.active() ? "CASHIER_ACTIVATED" : "CASHIER_DEACTIVATED", "user", id, null);
        }
        return view(users.findById(id).orElseThrow());
    }

    /** Super-admin boshqa xodimning (yoki o'zining) parolini almashtiradi */
    public void resetPassword(long actorId, long id, ResetPasswordRequest req) {
        actors.admin(actorId);
        requirePassword(req.newPassword());
        String hash = hasher.hash(req.newPassword());
        tx.executeWithoutResult(s -> {
            users.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Foydalanuvchi topilmadi"));
            users.updatePassword(id, hash);
            tokens.revokeActive(id, null);
            audit.log(actorId, "PASSWORD_RESET", "user", id, null);
        });
    }

    /**
     * O'z parolini almashtirish: joriy parol shart. Noto'g'ri joriy parol ham xato urinish hisoblanadi (o'g'irlangan token bilan
     * parolni taxmin qilib bo'lmasligi uchun) va natija istisnodan oldin saqlanadi. Muvaffaqiyatda barcha kompyuterlardan chiqariladi.
     */
    public void changeOwnPassword(long actorId, ChangePasswordRequest req) {
        actors.active(actorId);
        requirePassword(req.newPassword());
        if (req.newPassword().equals(req.currentPassword())) throw new BadRequestException("Yangi parol joriy paroldan farq qilsin");
        String newHash = hasher.hash(req.newPassword());

        Outcome outcome = tx.execute(s -> {
            PosUser me = users.findByIdForUpdate(actorId).filter(PosUser::active).orElse(null);
            if (me == null) return Outcome.INVALID;
            if (me.locked()) return Outcome.LOCKED;
            if (!hasher.matches(req.currentPassword(), me.passwordHash())) {
                users.recordFailure(actorId, maxFailures, lockMinutes);
                return Outcome.INVALID;
            }
            users.updatePassword(actorId, newHash);
            tokens.revokeActive(actorId, null);
            audit.log(actorId, "PASSWORD_CHANGED", "user", actorId, null);
            return Outcome.OK;
        });
        switch (outcome) {
            case LOCKED -> throw new TooManyRequestsException("Juda ko'p xato urinish. Birozdan keyin qayta urinib ko'ring");
            case INVALID -> throw new BadRequestException("Joriy parol noto'g'ri");
            default -> { }
        }
    }

    private enum Outcome { OK, INVALID, LOCKED }

    private static UserView view(PosUser u) {
        return new UserView(u.id(), u.username(), u.fullName(), u.role(), u.active(), u.maxDiscountPercent(), u.locked());
    }

    static String requireUsername(String username) {
        String n = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        if (!USERNAME.matcher(n).matches()) {
            throw new BadRequestException("Login 3–32 belgidan iborat bo'lsin: lotin harflari, raqamlar, '.', '_' yoki '-'");
        }
        return n;
    }

    static String requireFullName(String fullName) {
        String t = fullName == null ? "" : fullName.trim();
        if (t.isEmpty() || t.length() > 100) throw new BadRequestException("Ism-familiya bo'sh bo'lmasin va 100 belgidan oshmasin");
        return t;
    }

    static void requirePassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new BadRequestException("Parol kamida " + MIN_PASSWORD_LENGTH + " belgidan iborat bo'lsin");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) throw new BadRequestException("Parol juda uzun");
    }
}
