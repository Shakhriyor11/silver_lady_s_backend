package com.portfolio.silver_lady_s.pos.returns;

import com.portfolio.silver_lady_s.pos.domain.Money;
import com.portfolio.silver_lady_s.pos.domain.PaymentMethod;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Qaytarish uchun sotuvni o'qish va qaytarish yozuvlari (pos_sale_returns, pos_return_items, pos_refund_payments) */
@Repository
@RequiredArgsConstructor
public class PosReturnRepository {

    public record SaleHeader(long id, UUID uuid, String receiptNo, String status, Instant createdAt, long cashierId, String cashierName,
                             long customerId, String customerName, long totalTiyin, long cashbackSpentTiyin, long cashbackEarnedTiyin) {
    }

    public record SaleItemRow(long id, int lineNo, long productId, Long sizeEntryId, String name, String sizeLabel, int qty, int returnedQty,
                              long lineTotalTiyin, Long unitCostTiyin, long lineCashbackSpentTiyin, long lineCashbackEarnedTiyin) {
    }

    public record SavedReturn(long id, UUID uuid, long saleId, String type, long cashierId) {
    }

    private static final String HEADER_SQL = """
            SELECT s.id, s.uuid, s.receipt_no, s.status, s.created_at, s.cashier_id, u.full_name AS cashier_name, s.customer_id,
                   COALESCE(c.full_name, c.phone) AS customer_name, s.total_tiyin, s.cashback_spent_tiyin, s.cashback_earned_tiyin
            FROM pos_sales s
            JOIN pos_users u ON u.id = s.cashier_id
            JOIN pos_customers c ON c.id = s.customer_id
            """;

    private final JdbcClient jdbc;

    private static SaleHeader mapHeader(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new SaleHeader(rs.getLong("id"), rs.getObject("uuid", UUID.class), rs.getString("receipt_no"), rs.getString("status"),
                rs.getTimestamp("created_at").toInstant(), rs.getLong("cashier_id"), rs.getString("cashier_name"),
                rs.getLong("customer_id"), rs.getString("customer_name"), rs.getLong("total_tiyin"),
                rs.getLong("cashback_spent_tiyin"), rs.getLong("cashback_earned_tiyin"));
    }

    public Optional<Long> findSaleIdByReceipt(String receiptNo) {
        return jdbc.sql("SELECT id FROM pos_sales WHERE receipt_no = :r").param("r", receiptNo).query(Long.class).optional();
    }

    public Optional<SaleHeader> findHeader(long saleId) {
        return jdbc.sql(HEADER_SQL + " WHERE s.id = :id").param("id", saleId).query(PosReturnRepository::mapHeader).optional();
    }

    public List<SaleHeader> recent(int limit) {
        return jdbc.sql(HEADER_SQL + " ORDER BY s.id DESC LIMIT :limit").param("limit", limit).query(PosReturnRepository::mapHeader).list();
    }

    /** Sotuv qatorini qulflaydi: shu sotuvga parallel qaytarishlar ketma-ket bajariladi (qaytarilgan miqdor eskirmasligi uchun) */
    public Optional<SaleHeader> lockSale(long saleId) {
        jdbc.sql("SELECT id FROM pos_sales WHERE id = :id FOR UPDATE").param("id", saleId).query(Long.class).optional();
        return findHeader(saleId);
    }

    public List<SaleItemRow> items(long saleId) {
        return jdbc.sql("""
                        SELECT i.id, i.line_no, i.product_id, i.size_entry_id, i.product_name, i.size_label, i.qty,
                               COALESCE((SELECT SUM(r.qty) FROM pos_return_items r WHERE r.sale_item_id = i.id), 0) AS returned,
                               i.line_total_tiyin, i.unit_cost_tiyin, i.line_cashback_spent_tiyin, i.line_cashback_earned_tiyin
                        FROM pos_sale_items i WHERE i.sale_id = :id ORDER BY i.line_no""")
                .param("id", saleId)
                .query((rs, i) -> new SaleItemRow(rs.getLong("id"), rs.getInt("line_no"), rs.getLong("product_id"),
                        (Long) rs.getObject("size_entry_id"), rs.getString("product_name"), rs.getString("size_label"), rs.getInt("qty"),
                        rs.getInt("returned"), rs.getLong("line_total_tiyin"), (Long) rs.getObject("unit_cost_tiyin"),
                        rs.getLong("line_cashback_spent_tiyin"), rs.getLong("line_cashback_earned_tiyin")))
                .list();
    }

    public Map<PaymentMethod, Money> payments(long saleId) {
        return methodMap("SELECT method, amount_tiyin AS amount FROM pos_payments WHERE sale_id = :id ORDER BY id", saleId);
    }

    public Map<PaymentMethod, Money> refundedByMethod(long saleId) {
        return methodMap("""
                SELECT p.method, SUM(p.amount_tiyin) AS amount FROM pos_refund_payments p
                JOIN pos_sale_returns r ON r.id = p.return_id WHERE r.sale_id = :id GROUP BY p.method""", saleId);
    }

    private Map<PaymentMethod, Money> methodMap(String sql, long saleId) {
        Map<PaymentMethod, Money> map = new EnumMap<>(PaymentMethod.class);
        jdbc.sql(sql).param("id", saleId)
                .query((rs, i) -> Map.entry(PaymentMethod.valueOf(rs.getString("method")), Money.ofTiyin(rs.getLong("amount"))))
                .list().forEach(e -> map.put(e.getKey(), e.getValue()));
        return map;
    }

    public int countReturns(long saleId) {
        return jdbc.sql("SELECT count(*) FROM pos_sale_returns WHERE sale_id = :id").param("id", saleId).query(Integer.class).single();
    }

    public Optional<SavedReturn> findReturnByUuid(UUID uuid) {
        return jdbc.sql("SELECT id, uuid, sale_id, type, cashier_id FROM pos_sale_returns WHERE uuid = :u").param("u", uuid)
                .query((rs, i) -> new SavedReturn(rs.getLong("id"), rs.getObject("uuid", UUID.class), rs.getLong("sale_id"),
                        rs.getString("type"), rs.getLong("cashier_id")))
                .optional();
    }

    /** Qaytarishdagi (qator → miqdor) — takror yuborishni solishtirish uchun */
    public Map<Long, Integer> returnedQtyByItem(long returnId) {
        Map<Long, Integer> map = new java.util.TreeMap<>();
        jdbc.sql("SELECT sale_item_id, qty FROM pos_return_items WHERE return_id = :id").param("id", returnId)
                .query((rs, i) -> Map.entry(rs.getLong("sale_item_id"), rs.getInt("qty"))).list()
                .forEach(e -> map.put(e.getKey(), e.getValue()));
        return map;
    }

    public record ReturnRow(long id, UUID uuid, String type, long gross, long money, long restored, long reversed, long withheld, boolean restocked) {
    }

    public ReturnRow findReturn(long returnId) {
        return jdbc.sql("""
                        SELECT id, uuid, type, refund_gross_tiyin, refund_money_tiyin, cashback_restored_tiyin, cashback_reversed_tiyin,
                               cashback_withheld_tiyin, restocked FROM pos_sale_returns WHERE id = :id""")
                .param("id", returnId)
                .query((rs, i) -> new ReturnRow(rs.getLong("id"), rs.getObject("uuid", UUID.class), rs.getString("type"),
                        rs.getLong("refund_gross_tiyin"), rs.getLong("refund_money_tiyin"), rs.getLong("cashback_restored_tiyin"),
                        rs.getLong("cashback_reversed_tiyin"), rs.getLong("cashback_withheld_tiyin"), rs.getBoolean("restocked")))
                .single();
    }

    public Map<PaymentMethod, Money> refundPayments(long returnId) {
        return methodMap("SELECT method, amount_tiyin AS amount FROM pos_refund_payments WHERE return_id = :id ORDER BY id", returnId);
    }

    public long insertReturn(UUID uuid, long saleId, String type, long cashierId, Long shiftId, String reason, long gross, long money,
                             long restored, long reversed, long withheld, boolean restocked, Instant at) {
        return jdbc.sql("""
                        INSERT INTO pos_sale_returns (uuid, sale_id, type, cashier_id, shift_id, reason, refund_gross_tiyin, refund_money_tiyin,
                                                      cashback_restored_tiyin, cashback_reversed_tiyin, cashback_withheld_tiyin, restocked, created_at)
                        VALUES (:uuid, :saleId, :type, :cashierId, :shiftId, :reason, :gross, :money, :restored, :reversed, :withheld,
                                :restocked, :at)
                        RETURNING id""")
                .param("uuid", uuid).param("saleId", saleId).param("type", type).param("cashierId", cashierId).param("shiftId", shiftId)
                .param("reason", reason).param("gross", gross).param("money", money).param("restored", restored)
                .param("reversed", reversed).param("withheld", withheld).param("restocked", restocked).param("at", Timestamp.from(at))
                .query(Long.class).single();
    }

    public void insertItem(long returnId, long saleItemId, int qty, long refund, Long cost, long cashbackSpent, long cashbackEarned) {
        jdbc.sql("""
                        INSERT INTO pos_return_items (return_id, sale_item_id, qty, refund_tiyin, cost_tiyin, cashback_spent_tiyin, cashback_earned_tiyin)
                        VALUES (:r, :i, :q, :refund, :cost, :spent, :earned)""")
                .param("r", returnId).param("i", saleItemId).param("q", qty).param("refund", refund).param("cost", cost)
                .param("spent", cashbackSpent).param("earned", cashbackEarned).update();
    }

    public void insertRefundPayment(long returnId, PaymentMethod method, long amount) {
        jdbc.sql("INSERT INTO pos_refund_payments (return_id, method, amount_tiyin) VALUES (:r, :m, :a)")
                .param("r", returnId).param("m", method.name()).param("a", amount).update();
    }

    public void insertCashMovement(long shiftId, long amountNegative, long saleId, long returnId, Instant at) {
        jdbc.sql("INSERT INTO pos_cash_movements (shift_id, type, amount_tiyin, sale_id, return_id, created_at) VALUES (:sh, 'REFUND', :a, :s, :r, :at)")
                .param("sh", shiftId).param("a", amountNegative).param("s", saleId).param("r", returnId).param("at", Timestamp.from(at)).update();
    }

    /** reason: RETURN | VOID. resulting null — qoldiqqa qo'yib bo'lmadi (mahsulot/o'lcham saytdan o'chirilgan): shortfall = requested */
    public void insertStockMovement(long saleId, long returnId, long productId, Long sizeEntryId, String reason, int requested,
                                    int applied, Integer resulting, Instant at) {
        jdbc.sql("""
                        INSERT INTO pos_stock_movements (sale_id, return_id, product_id, size_entry_id, reason, requested_delta, applied_delta,
                                                         shortfall, resulting_quantity, created_at)
                        VALUES (:s, :r, :p, :e, :reason, :req, :app, :short, :res, :at)""")
                .param("s", saleId).param("r", returnId).param("p", productId).param("e", sizeEntryId).param("reason", reason)
                .param("req", requested).param("app", applied).param("short", requested - applied).param("res", resulting)
                .param("at", Timestamp.from(at)).update();
    }

    public void updateSaleStatus(long saleId, String status) {
        jdbc.sql("UPDATE pos_sales SET status = :s WHERE id = :id").param("s", status).param("id", saleId).update();
    }
}
