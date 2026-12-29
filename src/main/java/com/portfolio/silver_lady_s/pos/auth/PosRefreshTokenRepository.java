package com.portfolio.silver_lady_s.pos.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/** pos_refresh_tokens. Token'ning o'zi emas, SHA-256 xeshi saqlanadi (baza oqib ketsa ham token ishlatib bo'lmaydi). */
@Repository
@RequiredArgsConstructor
public class PosRefreshTokenRepository {

    /**
     * @param revokedRecently bekor qilinganiga {@code graceSeconds} soniyadan oshmagan (parallel yangilash poygasi)
     */
    public record Stored(long id, long userId, UUID deviceId, boolean revoked, boolean revokedRecently, boolean expired) {
    }

    private final JdbcClient jdbc;

    public void insert(long userId, String tokenHash, UUID deviceId, int days) {
        jdbc.sql("""
                        INSERT INTO pos_refresh_tokens (user_id, token_hash, device_id, expires_at)
                        VALUES (:userId, :hash, :deviceId, now() + make_interval(days => :days))""")
                .param("userId", userId).param("hash", tokenHash).param("deviceId", deviceId).param("days", days)
                .update();
    }

    public Optional<Stored> findByHashForUpdate(String tokenHash, int graceSeconds) {
        return jdbc.sql("""
                        SELECT id, user_id, device_id, revoked_at IS NOT NULL AS revoked,
                               (revoked_at IS NOT NULL AND revoked_at > now() - make_interval(secs => :grace)) AS revoked_recently,
                               expires_at <= now() AS expired
                        FROM pos_refresh_tokens WHERE token_hash = :hash FOR UPDATE""")
                .param("hash", tokenHash).param("grace", graceSeconds)
                .query((rs, i) -> new Stored(rs.getLong("id"), rs.getLong("user_id"),
                        rs.getObject("device_id", UUID.class), rs.getBoolean("revoked"),
                        rs.getBoolean("revoked_recently"), rs.getBoolean("expired")))
                .optional();
    }

    public void revoke(long id) {
        jdbc.sql("UPDATE pos_refresh_tokens SET revoked_at = now() WHERE id = :id AND revoked_at IS NULL")
                .param("id", id).update();
    }

    /** @param deviceId null bo'lsa — foydalanuvchining hamma kompyuterlari */
    public int revokeActive(long userId, UUID deviceId) {
        if (deviceId == null) {
            return jdbc.sql("UPDATE pos_refresh_tokens SET revoked_at = now() WHERE user_id = :userId AND revoked_at IS NULL")
                    .param("userId", userId).update();
        }
        return jdbc.sql("""
                        UPDATE pos_refresh_tokens SET revoked_at = now()
                        WHERE user_id = :userId AND revoked_at IS NULL AND device_id = :deviceId""")
                .param("userId", userId).param("deviceId", deviceId).update();
    }

    public int deleteExpiredAndRevoked() {
        return jdbc.sql("""
                        DELETE FROM pos_refresh_tokens
                        WHERE expires_at < now() OR revoked_at < now() - interval '7 days'""").update();
    }

    /** Kompyuterni ro'yxatga oladi / "oxirgi ko'rilgan"ni yangilaydi. @return kompyuter bloklanganmi */
    public boolean touchDevice(UUID deviceId, String name) {
        return jdbc.sql("""
                        INSERT INTO pos_devices (id, name, last_seen_at) VALUES (:id, :name, now())
                        ON CONFLICT (id) DO UPDATE SET last_seen_at = now(), name = COALESCE(EXCLUDED.name, pos_devices.name)
                        RETURNING revoked_at IS NOT NULL""")
                .param("id", deviceId).param("name", name)
                .query(Boolean.class).single();
    }
}
