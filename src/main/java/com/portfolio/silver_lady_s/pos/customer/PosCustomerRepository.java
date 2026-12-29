package com.portfolio.silver_lady_s.pos.customer;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class PosCustomerRepository {

    /** Normallashtirilgan, saqlashga tayyor qiymatlar */
    public record Row(String phone, String fullName, LocalDate birthDate, PosGender gender, String note) {
    }

    private static final String COLUMNS = "id, uuid, phone, full_name, birth_date, gender, note, created_at";

    private static final RowMapper<PosCustomer> MAPPER = (rs, i) -> {
        Date birth = rs.getDate("birth_date");
        String gender = rs.getString("gender");
        Timestamp created = rs.getTimestamp("created_at");
        return new PosCustomer(
                rs.getLong("id"),
                rs.getObject("uuid", UUID.class),
                rs.getString("phone"),
                rs.getString("full_name"),
                birth == null ? null : birth.toLocalDate(),
                gender == null ? null : PosGender.valueOf(gender),
                rs.getString("note"),
                created.toInstant());
    };

    private final JdbcClient jdbc;

    public Optional<PosCustomer> findById(long id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM pos_customers WHERE id = :id").param("id", id).query(MAPPER).optional();
    }

    public Optional<PosCustomer> findByUuid(UUID uuid) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM pos_customers WHERE uuid = :uuid").param("uuid", uuid).query(MAPPER).optional();
    }

    public Optional<PosCustomer> findByPhone(String phone) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM pos_customers WHERE phone = :phone").param("phone", phone).query(MAPPER).optional();
    }

    /** Telefon bo'lagi yoki ism bo'yicha; ikkalasi ham null bo'lsa — oxirgi qo'shilganlar. ILIKE kirill harflarda ham katta-kichikni farqlamaydi. */
    public List<PosCustomer> search(String phoneDigits, String namePart, int limit) {
        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + " FROM pos_customers WHERE TRUE");
        if (phoneDigits != null) sql.append(" AND phone LIKE :phone");
        if (namePart != null) sql.append(" AND full_name ILIKE :name");
        sql.append(" ORDER BY id DESC LIMIT :limit");
        var q = jdbc.sql(sql.toString()).param("limit", limit);
        if (phoneDigits != null) q = q.param("phone", "%" + escapeLike(phoneDigits) + "%");
        if (namePart != null) q = q.param("name", "%" + escapeLike(namePart) + "%");
        return q.query(MAPPER).list();
    }

    /** Raqamlar bilan tugaydigan telefonlar (kassada oxirgi 4 ta raqam bilan topish) */
    public List<PosCustomer> findByPhoneEnding(String digits, int limit) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM pos_customers WHERE phone LIKE :phone ORDER BY id DESC LIMIT :limit")
                .param("phone", "%" + escapeLike(digits)).param("limit", limit).query(MAPPER).list();
    }

    public long insert(Row row, UUID uuid, long createdBy) {
        return jdbc.sql("""
                        INSERT INTO pos_customers (uuid, phone, full_name, birth_date, gender, note, created_by)
                        VALUES (COALESCE(CAST(:uuid AS uuid), gen_random_uuid()), :phone, :fullName, :birthDate, :gender, :note, :createdBy)
                        RETURNING id""")
                .param("uuid", uuid, java.sql.Types.OTHER)
                .param("phone", row.phone()).param("fullName", row.fullName())
                .param("birthDate", row.birthDate() == null ? null : Date.valueOf(row.birthDate()), java.sql.Types.DATE)
                .param("gender", row.gender() == null ? null : row.gender().name())
                .param("note", row.note()).param("createdBy", createdBy)
                .query(Long.class).single();
    }

    public void update(long id, Row row, long updatedBy) {
        jdbc.sql("""
                        UPDATE pos_customers SET phone = :phone, full_name = :fullName, birth_date = :birthDate, gender = :gender,
                            note = :note, updated_by = :updatedBy, updated_at = now()
                        WHERE id = :id""")
                .param("id", id).param("phone", row.phone()).param("fullName", row.fullName())
                .param("birthDate", row.birthDate() == null ? null : Date.valueOf(row.birthDate()), java.sql.Types.DATE)
                .param("gender", row.gender() == null ? null : row.gender().name())
                .param("note", row.note()).param("updatedBy", updatedBy)
                .update();
    }

    // ── maydon qoidalari ─────────────────────────────────────────────────────────────────────────────────────────
    public List<PosFieldRule> findFieldRules() {
        List<PosFieldRule> rules = new ArrayList<>(jdbc.sql("SELECT field, required, show_on_receipt FROM pos_customer_field_rules")
                .query((rs, i) -> new PosFieldRule(PosCustomerField.valueOf(rs.getString("field")),
                        rs.getBoolean("required"), rs.getBoolean("show_on_receipt"))).list());
        rules.sort(Comparator.comparing(PosFieldRule::field));
        return rules;
    }

    public void updateFieldRule(PosFieldRule rule) {
        jdbc.sql("UPDATE pos_customer_field_rules SET required = :required, show_on_receipt = :show WHERE field = :field")
                .param("required", rule.required()).param("show", rule.showOnReceipt()).param("field", rule.field().name())
                .update();
    }

    /** LIKE maxsus belgilarini qochiradi (PostgreSQL'da standart qochirish belgisi — teskari slesh) */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
