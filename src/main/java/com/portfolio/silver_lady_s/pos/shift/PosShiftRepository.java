package com.portfolio.silver_lady_s.pos.shift;

import com.portfolio.silver_lady_s.pos.domain.PaymentMethod;
import com.portfolio.silver_lady_s.pos.shift.PosShiftDtos.MethodAmount;
import com.portfolio.silver_lady_s.pos.shift.PosShiftDtos.SoldItem;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Optional;

/** pos_shifts va pos_cash_movements */
@Repository
@RequiredArgsConstructor
public class PosShiftRepository {

    public record ShiftRow(long id, long cashierId, String cashierName, String status, Instant openedAt, long openingCashTiyin,
                           Instant closedAt, Long expectedCashTiyin, Long countedCashTiyin, Long differenceTiyin, String note) {
    }

    public record Totals(int salesCount, long salesTotal, long manualDiscount, long cashbackSpent, long cashbackEarned, int returnsCount,
                         int voidsCount, long refundGross, List<MethodAmount> payments, List<MethodAmount> refunds, long cashSales,
                         long cashRefunds) {
    }

    private static final String SHIFT_SQL = "SELECT s.*, u.full_name AS cashier_name FROM pos_shifts s JOIN pos_users u ON u.id = s.cashier_id";

    private final JdbcClient jdbc;

    private static ShiftRow map(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        Timestamp closed = rs.getTimestamp("closed_at");
        return new ShiftRow(rs.getLong("id"), rs.getLong("cashier_id"), rs.getString("cashier_name"), rs.getString("status"),
                rs.getTimestamp("opened_at").toInstant(), rs.getLong("opening_cash_tiyin"), closed == null ? null : closed.toInstant(),
                (Long) rs.getObject("expected_cash_tiyin"), (Long) rs.getObject("counted_cash_tiyin"),
                (Long) rs.getObject("difference_tiyin"), rs.getString("note"));
    }

    public Optional<ShiftRow> findOpen(long cashierId) {
        return jdbc.sql(SHIFT_SQL + " WHERE s.cashier_id = :c AND s.status = 'OPEN'").param("c", cashierId).query(PosShiftRepository::map).optional();
    }

    public Optional<ShiftRow> find(long id) {
        return jdbc.sql(SHIFT_SQL + " WHERE s.id = :id").param("id", id).query(PosShiftRepository::map).optional();
    }

    /** Yopish uchun qulflaydi: ichkaridagi sotuvlar (FOR SHARE) tugaguncha kutadi, keyingilari "smena yopilgan" ko'radi */
    public Optional<ShiftRow> findForUpdate(long id) {
        jdbc.sql("SELECT id FROM pos_shifts WHERE id = :id FOR UPDATE").param("id", id).query(Long.class).optional();
        return find(id);
    }

    public List<ShiftRow> recent(int limit) {
        return jdbc.sql(SHIFT_SQL + " ORDER BY s.id DESC LIMIT :limit").param("limit", limit).query(PosShiftRepository::map).list();
    }

    public long open(long cashierId, long openingCashTiyin, Instant at) {
        long id = jdbc.sql("INSERT INTO pos_shifts (cashier_id, status, opened_at, opening_cash_tiyin) VALUES (:c, 'OPEN', :at, :cash) RETURNING id")
                .param("c", cashierId).param("at", Timestamp.from(at)).param("cash", openingCashTiyin).query(Long.class).single();
        jdbc.sql("INSERT INTO pos_cash_movements (shift_id, type, amount_tiyin, created_at) VALUES (:s, 'OPENING', :a, :at)")
                .param("s", id).param("a", openingCashTiyin).param("at", Timestamp.from(at)).update();
        return id;
    }

    public void close(long shiftId, long closedBy, long expected, Long counted, String note, Instant at) {
        jdbc.sql("""
                        UPDATE pos_shifts SET status = 'CLOSED', closed_at = :at, closed_by = :by, expected_cash_tiyin = :expected,
                                              counted_cash_tiyin = :counted, difference_tiyin = :difference, note = :note
                        WHERE id = :id AND status = 'OPEN'""")
                .param("at", Timestamp.from(at)).param("by", closedBy).param("expected", expected).param("counted", counted)
                .param("difference", counted == null ? null : counted - expected).param("note", note).param("id", shiftId).update();
    }

    /** Kutilgan naqd = barcha naqd harakatlar yig'indisi (ochilish + sotuv − qaytarish) */
    public long expectedCash(long shiftId) {
        return jdbc.sql("SELECT COALESCE(SUM(amount_tiyin), 0) FROM pos_cash_movements WHERE shift_id = :id").param("id", shiftId)
                .query(Long.class).single();
    }

    /** Shu smenada sotilgan qatorlar, sotilish tartibida. Qaytarilgan soni — qaytarish qaysi smenada bo'lganidan qat'i nazar. */
    public List<SoldItem> soldItems(long shiftId) {
        Map<String, List<MethodAmount>> paid = new HashMap<>();
        jdbc.sql("""
                        SELECT s.receipt_no, p.method, SUM(p.amount_tiyin) AS amount FROM pos_payments p JOIN pos_sales s ON s.id = p.sale_id
                        WHERE s.shift_id = :id GROUP BY s.receipt_no, p.method ORDER BY s.receipt_no, p.method""")
                .param("id", shiftId)
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> paid
                        .computeIfAbsent(rs.getString("receipt_no"), k -> new ArrayList<>())
                        .add(new MethodAmount(PaymentMethod.valueOf(rs.getString("method")), rs.getLong("amount"))));
        return jdbc.sql("""
                        SELECT s.receipt_no, s.created_at, s.status, s.cashback_spent_tiyin, i.unit_price_tiyin, i.product_name, i.size_label, i.qty, i.line_total_tiyin,
                               COALESCE((SELECT SUM(ri.qty) FROM pos_return_items ri JOIN pos_sale_returns r ON r.id = ri.return_id
                                         WHERE ri.sale_item_id = i.id AND r.type = 'RETURN'), 0) AS returned_qty
                        FROM pos_sales s JOIN pos_sale_items i ON i.sale_id = s.id
                        WHERE s.shift_id = :id ORDER BY s.created_at, s.id, i.line_no""")
                .param("id", shiftId)
                .query((rs, n) -> new SoldItem(rs.getString("receipt_no"), rs.getTimestamp("created_at").toInstant(),
                        rs.getString("product_name"), rs.getString("size_label"), rs.getInt("qty"), rs.getLong("unit_price_tiyin"), rs.getLong("line_total_tiyin"),
                        rs.getInt("returned_qty"), "VOIDED".equals(rs.getString("status")),
                        paid.getOrDefault(rs.getString("receipt_no"), List.of()), rs.getLong("cashback_spent_tiyin")))
                .list();
    }

    public Totals totals(long shiftId) {
        long[] s = jdbc.sql("""
                        SELECT COUNT(*) AS cnt, COALESCE(SUM(total_tiyin), 0) AS total, COALESCE(SUM(manual_discount_tiyin), 0) AS manual,
                               COALESCE(SUM(cashback_spent_tiyin), 0) AS cb_spent, COALESCE(SUM(cashback_earned_tiyin), 0) AS cb_earned
                        FROM pos_sales WHERE shift_id = :id""").param("id", shiftId)
                .query((rs, i) -> new long[]{rs.getLong("cnt"), rs.getLong("total"), rs.getLong("manual"), rs.getLong("cb_spent"), rs.getLong("cb_earned")}).single();
        long[] r = jdbc.sql("""
                        SELECT COALESCE(SUM(CASE WHEN type = 'RETURN' THEN 1 ELSE 0 END), 0) AS returns_cnt,
                               COALESCE(SUM(CASE WHEN type = 'VOID' THEN 1 ELSE 0 END), 0) AS voids_cnt,
                               COALESCE(SUM(refund_gross_tiyin), 0) AS gross
                        FROM pos_sale_returns WHERE shift_id = :id""").param("id", shiftId)
                .query((rs, i) -> new long[]{rs.getLong("returns_cnt"), rs.getLong("voids_cnt"), rs.getLong("gross")}).single();
        long[] cash = jdbc.sql("""
                        SELECT COALESCE(SUM(CASE WHEN type = 'SALE' THEN amount_tiyin ELSE 0 END), 0) AS sales,
                               COALESCE(SUM(CASE WHEN type = 'REFUND' THEN -amount_tiyin ELSE 0 END), 0) AS refunds
                        FROM pos_cash_movements WHERE shift_id = :id""").param("id", shiftId)
                .query((rs, i) -> new long[]{rs.getLong("sales"), rs.getLong("refunds")}).single();
        List<MethodAmount> payments = byMethod("""
                SELECT p.method, SUM(p.amount_tiyin) AS amount FROM pos_payments p JOIN pos_sales s ON s.id = p.sale_id
                WHERE s.shift_id = :id GROUP BY p.method ORDER BY p.method""", shiftId);
        List<MethodAmount> refunds = byMethod("""
                SELECT p.method, SUM(p.amount_tiyin) AS amount FROM pos_refund_payments p JOIN pos_sale_returns r ON r.id = p.return_id
                WHERE r.shift_id = :id GROUP BY p.method ORDER BY p.method""", shiftId);
        return new Totals((int) s[0], s[1], s[2], s[3], s[4], (int) r[0], (int) r[1], r[2], payments, refunds, cash[0], cash[1]);
    }

    private List<MethodAmount> byMethod(String sql, long shiftId) {
        return jdbc.sql(sql).param("id", shiftId)
                .query((rs, i) -> new MethodAmount(PaymentMethod.valueOf(rs.getString("method")), rs.getLong("amount"))).list();
    }
}
