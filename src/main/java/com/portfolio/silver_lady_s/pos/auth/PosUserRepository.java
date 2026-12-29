package com.portfolio.silver_lady_s.pos.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/** pos_users. Vaqt taqqoslari (blok, muddat) bazaning now() bilan — kompyuterlar soatiga bog'liq emas. */
@Repository
@RequiredArgsConstructor
public class PosUserRepository {

    private static final String COLUMNS = """
            id, username, password_hash, full_name, role, active, failed_login_count, locked_until,
            (locked_until IS NOT NULL AND locked_until > now()) AS locked, max_discount_percent""";

    private static final RowMapper<PosUser> MAPPER = (rs, i) -> {
        Timestamp lockedUntil = rs.getTimestamp("locked_until");
        return new PosUser(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("password_hash"),
                rs.getString("full_name"),
                PosRole.valueOf(rs.getString("role")),
                rs.getBoolean("active"),
                rs.getInt("failed_login_count"),
                lockedUntil == null ? null : lockedUntil.toInstant(),
                rs.getBoolean("locked"),
                rs.getInt("max_discount_percent"));
    };

    private final JdbcClient jdbc;

    public Optional<PosUser> findById(long id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM pos_users WHERE id = :id")
                .param("id", id).query(MAPPER).optional();
    }

    /** Qatorni qulflaydi: parallel login urinishlari xato sanog'ini yo'qotmaydi. Tranzaksiya ichida chaqiring. */
    public Optional<PosUser> findByUsernameForUpdate(String username) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM pos_users WHERE lower(username) = lower(:username) FOR UPDATE")
                .param("username", username).query(MAPPER).optional();
    }

    public void recordSuccess(long id) {
        jdbc.sql("UPDATE pos_users SET failed_login_count = 0, locked_until = NULL WHERE id = :id")
                .param("id", id).update();
    }

    /**
     * Xato urinishni qayd etadi; {@code maxFailures}-xatoda sanoq nolga tushadi va {@code lockMinutes} daqiqaga bloklanadi.
     * Qator oldindan qulflangan bo'lishi kerak ({@link #findByUsernameForUpdate}).
     * @return shu urinishdan keyin akkaunt bloklandimi
     */
    public boolean recordFailure(long id, int maxFailures, int lockMinutes) {
        return jdbc.sql("""
                        UPDATE pos_users SET
                            failed_login_count = CASE WHEN failed_login_count + 1 >= :max THEN 0 ELSE failed_login_count + 1 END,
                            locked_until = CASE WHEN failed_login_count + 1 >= :max
                                                THEN now() + make_interval(mins => :lock) ELSE locked_until END
                        WHERE id = :id
                        RETURNING (locked_until IS NOT NULL AND locked_until > now())""")
                .param("id", id).param("max", maxFailures).param("lock", lockMinutes)
                .query(Boolean.class).single();
    }

    public long create(String username, String passwordHash, String fullName, PosRole role, int maxDiscountPercent, Long createdBy) {
        return jdbc.sql("""
                        INSERT INTO pos_users (username, password_hash, full_name, role, max_discount_percent, created_by)
                        VALUES (:username, :hash, :fullName, :role, :maxDiscount, :createdBy) RETURNING id""")
                .param("username", username).param("hash", passwordHash).param("fullName", fullName)
                .param("role", role.name()).param("maxDiscount", maxDiscountPercent).param("createdBy", createdBy)
                .query(Long.class).single();
    }

    public List<PosUser> findAll() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM pos_users ORDER BY active DESC, role, lower(username)").query(MAPPER).list();
    }

    public boolean existsByUsername(String username) {
        return jdbc.sql("SELECT count(*) FROM pos_users WHERE lower(username) = lower(:u)").param("u", username)
                .query(Long.class).single() > 0;
    }

    public void updateFullName(long id, String fullName) {
        jdbc.sql("UPDATE pos_users SET full_name = :n WHERE id = :id").param("n", fullName).param("id", id).update();
    }

    public void updateMaxDiscountPercent(long id, int percent) {
        jdbc.sql("UPDATE pos_users SET max_discount_percent = :p WHERE id = :id").param("p", percent).param("id", id).update();
    }

    public void setActive(long id, boolean active) {
        jdbc.sql("UPDATE pos_users SET active = :a, deactivated_at = CASE WHEN :a THEN NULL ELSE now() END WHERE id = :id")
                .param("a", active).param("id", id).update();
    }

    /** Yangi parol: xato urinishlar va blok ham tozalanadi */
    public void updatePassword(long id, String passwordHash) {
        jdbc.sql("UPDATE pos_users SET password_hash = :h, failed_login_count = 0, locked_until = NULL WHERE id = :id")
                .param("h", passwordHash).param("id", id).update();
    }

    public Optional<PosUser> findByIdForUpdate(long id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM pos_users WHERE id = :id FOR UPDATE").param("id", id).query(MAPPER).optional();
    }

    public long count() {
        return jdbc.sql("SELECT count(*) FROM pos_users").query(Long.class).single();
    }
}
