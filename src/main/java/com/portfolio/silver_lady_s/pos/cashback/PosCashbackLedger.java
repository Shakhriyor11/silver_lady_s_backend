package com.portfolio.silver_lady_s.pos.cashback;

import com.portfolio.silver_lady_s.exception.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * Cashback daftari: faqat qo'shiladi; balans = muddati o'tmagan kirim lotlarining qoldig'i. Sarflash FIFO: muddati eng
 * yaqin lotdan (muddatsizlar oxirida), teng bo'lsa eski lotdan (kassa dasturidagi CashbackLedger bilan bir xil).
 * Chaqiruvchining tranzaksiyasida ishlaydi; mijoz qatori oldindan qulflangan bo'lishi kerak (ikki parallel sarflash bo'lmasligi uchun).
 */
@Repository
@RequiredArgsConstructor
public class PosCashbackLedger {

    /** Kirim lotining qolgan qismi */
    public record Lot(long id, long customerId, long remainingTiyin, Instant expiresAt) {
    }

    // Bo'sh joylar ataylab: matn bloklari qator oxiridagi bo'shliqni olib tashlaydi
    private static final String LOT_REMAINING =
            " (l.amount_tiyin - COALESCE((SELECT SUM(a.amount_tiyin) FROM pos_cashback_allocations a WHERE a.lot_id = l.id), 0)) ";

    private final JdbcClient jdbc;

    public long balanceTiyin(long customerId, Instant now) {
        return activeLots(customerId, now).stream().mapToLong(Lot::remainingTiyin).sum();
    }

    public List<Lot> activeLots(long customerId, Instant now) {
        return jdbc.sql("""
                        SELECT l.id, l.customer_id, l.expires_at, """ + LOT_REMAINING + """
                         AS remaining
                        FROM pos_cashback_ledger l
                        WHERE l.customer_id = :customerId AND l.type IN ('EARN', 'RESTORE_SPEND')
                          AND (l.expires_at IS NULL OR l.expires_at > :now)
                          AND """ + LOT_REMAINING + """
                         > 0
                        ORDER BY l.expires_at IS NULL, l.expires_at, l.id""")
                .param("customerId", customerId)
                .param("now", Timestamp.from(now))
                .query((rs, i) -> {
                    Timestamp exp = rs.getTimestamp("expires_at");
                    return new Lot(rs.getLong("id"), rs.getLong("customer_id"), rs.getLong("remaining"),
                            exp == null ? null : exp.toInstant());
                }).list();
    }

    /** Daftar yozuvi tarix ko'rinishida; remaining — faqat kirim lotlari uchun (qancha qolgan, muddatidan qat'i nazar) */
    public record Entry(long id, String type, long amountTiyin, String receiptNo, Instant expiresAt, Instant createdAt, Long remainingTiyin) {
    }

    /** Eng yangisi birinchi */
    public List<Entry> history(long customerId, int limit) {
        return jdbc.sql("""
                        SELECT l.id, l.type, l.amount_tiyin, s.receipt_no, l.expires_at, l.created_at,
                               CASE WHEN l.type IN ('EARN', 'RESTORE_SPEND') THEN """ + LOT_REMAINING + """
                         END AS remaining
                        FROM pos_cashback_ledger l
                        LEFT JOIN pos_sales s ON s.id = l.sale_id
                        WHERE l.customer_id = :customerId
                        ORDER BY l.id DESC
                        LIMIT :limit""")
                .param("customerId", customerId).param("limit", limit)
                .query((rs, i) -> {
                    Timestamp exp = rs.getTimestamp("expires_at");
                    long remaining = rs.getLong("remaining");
                    Long remainingOrNull = rs.wasNull() ? null : remaining;      // wasNull — aynan getLong'dan keyin
                    return new Entry(rs.getLong("id"), rs.getString("type"), rs.getLong("amount_tiyin"), rs.getString("receipt_no"),
                            exp == null ? null : exp.toInstant(), rs.getTimestamp("created_at").toInstant(), remainingOrNull);
                }).list();
    }

    public long earn(long customerId, long amountTiyin, long saleId, Instant expiresAt, long createdBy, Instant at) {
        return insert(customerId, "EARN", amountTiyin, saleId, null, expiresAt, createdBy, at);
    }

    /** FIFO bo'yicha lotlardan yechadi; balans yetmasa 400 (tranzaksiya bekor bo'ladi) */
    public long spend(long customerId, long amountTiyin, long saleId, long createdBy, Instant at) {
        List<Lot> lots = activeLots(customerId, at);
        if (lots.stream().mapToLong(Lot::remainingTiyin).sum() < amountTiyin) {
            throw new BadRequestException("Cashback balansi yetarli emas");
        }
        long entryId = insert(customerId, "SPEND", -amountTiyin, saleId, null, null, createdBy, at);
        allocate(entryId, lots, amountTiyin);
        return entryId;
    }

    /** Qaytarishda: cashback bilan to'langan qism mijozga yangi lot sifatida qaytadi */
    public long restoreSpend(long customerId, long amountTiyin, long saleId, long returnId, Instant expiresAt, long createdBy, Instant at) {
        return insert(customerId, "RESTORE_SPEND", amountTiyin, saleId, returnId, expiresAt, createdBy, at);
    }

    /**
     * Qaytarishda: shu sotuvdan berilgan cashbackni qaytarib olish. Avval o'sha sotuv lotidan, keyin boshqa amaldagi
     * lotlardan (FIFO). Balans manfiy bo'lmaydi — yetmagani qaytariladi (chaqiruvchi puldan ushlaydi).
     * @return haqiqatda qaytarib olingan summa
     */
    public long reverseEarn(long customerId, long amountTiyin, long saleId, long returnId, long createdBy, Instant at) {
        List<Lot> lots = new java.util.ArrayList<>(activeLots(customerId, at));
        Long saleLotId = jdbc.sql("SELECT id FROM pos_cashback_ledger WHERE sale_id = :s AND type = 'EARN'")
                .param("s", saleId).query(Long.class).optional().orElse(null);
        lots.sort(java.util.Comparator.comparing((Lot l) -> !java.util.Objects.equals(l.id(), saleLotId)));   // barqaror: qolgan tartib FIFO

        long take = Math.min(amountTiyin, lots.stream().mapToLong(Lot::remainingTiyin).sum());
        if (take == 0) return 0;
        long entryId = insert(customerId, "REVERSE_EARN", -take, saleId, returnId, null, createdBy, at);
        allocate(entryId, lots, take);
        return take;
    }

    private void allocate(long consumerId, List<Lot> lots, long amountTiyin) {
        long remaining = amountTiyin;
        for (Lot lot : lots) {
            if (remaining == 0) break;
            long take = Math.min(remaining, lot.remainingTiyin());
            jdbc.sql("INSERT INTO pos_cashback_allocations (consumer_id, lot_id, amount_tiyin) VALUES (:c, :l, :a)")
                    .param("c", consumerId).param("l", lot.id()).param("a", take).update();
            remaining -= take;
        }
    }

    private long insert(long customerId, String type, long amountTiyin, long saleId, Long returnId, Instant expiresAt,
                        long createdBy, Instant at) {
        return jdbc.sql("""
                        INSERT INTO pos_cashback_ledger (customer_id, type, amount_tiyin, sale_id, return_id, expires_at, created_by, created_at)
                        VALUES (:customerId, :type, :amount, :saleId, :returnId, :expiresAt, :createdBy, :at)
                        RETURNING id""")
                .param("customerId", customerId).param("type", type).param("amount", amountTiyin)
                .param("saleId", saleId).param("returnId", returnId)
                .param("expiresAt", expiresAt == null ? null : Timestamp.from(expiresAt), java.sql.Types.TIMESTAMP)
                .param("createdBy", createdBy).param("at", Timestamp.from(at))
                .query(Long.class).single();
    }
}
