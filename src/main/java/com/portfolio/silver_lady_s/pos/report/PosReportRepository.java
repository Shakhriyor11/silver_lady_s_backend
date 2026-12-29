package com.portfolio.silver_lady_s.pos.report;

import com.portfolio.silver_lady_s.pos.domain.PaymentMethod;
import com.portfolio.silver_lady_s.pos.report.PosReportDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Hisobot so'rovlari (faqat o'qish). Davr: created_at ∈ [from; to). Sotuv — o'z vaqtida, qaytarish/bekor qilish — o'z vaqtida
 * hisoblanadi (oktyabr sotuvi noyabrda qaytsa, noyabrga tushadi) — kassa dasturidagi qoida.
 */
@Repository
@RequiredArgsConstructor
public class PosReportRepository {

    /**
     * Sotuv qatorlari (+) va qaytarilgan qatorlar (−) bitta ro'yxatda. cost NULL — tannarx noma'lum.
     * Qaytarishda tannarx faqat tovar omborga qaytgan bo'lsa ayriladi; qaytmagani — write_off (zarar).
     */
    private static final String LINES_SQL = """
            SELECT i.product_id AS pid, i.product_name AS name, i.qty AS sold_qty, 0 AS returned_qty,
                   i.line_total_tiyin AS revenue,
                   CASE WHEN i.unit_cost_tiyin IS NULL THEN NULL ELSE i.qty * i.unit_cost_tiyin END AS cost,
                   0 AS write_off
            FROM pos_sale_items i JOIN pos_sales s ON s.id = i.sale_id
            WHERE s.created_at >= :from AND s.created_at < :to
            UNION ALL
            SELECT i.product_id, i.product_name, 0, r.qty, -r.refund_tiyin,
                   CASE WHEN r.cost_tiyin IS NULL THEN NULL WHEN sr.restocked THEN -r.cost_tiyin ELSE 0 END,
                   CASE WHEN NOT sr.restocked THEN COALESCE(r.cost_tiyin, 0) ELSE 0 END
            FROM pos_return_items r
            JOIN pos_sale_items i ON i.id = r.sale_item_id
            JOIN pos_sale_returns sr ON sr.id = r.return_id
            WHERE sr.created_at >= :from AND sr.created_at < :to
            """;

    private final JdbcClient jdbc;

    private JdbcClient.StatementSpec sql(String sql, Period p) {
        return jdbc.sql(sql).param("from", Timestamp.from(p.start())).param("to", Timestamp.from(p.endExclusive()));
    }

    /** [count, total, site, manual] */
    public long[] salesTotals(Period p) {
        return sql("""
                SELECT COUNT(*) AS cnt, COALESCE(SUM(total_tiyin), 0) AS total,
                       COALESCE(SUM(site_discount_tiyin), 0) AS site, COALESCE(SUM(manual_discount_tiyin), 0) AS manual
                FROM pos_sales WHERE created_at >= :from AND created_at < :to""", p)
                .query((rs, i) -> new long[]{rs.getLong("cnt"), rs.getLong("total"), rs.getLong("site"), rs.getLong("manual")}).single();
    }

    /** type → [count, gross] */
    public Map<String, long[]> returnTotals(Period p) {
        Map<String, long[]> map = new HashMap<>();
        sql("""
                SELECT type, COUNT(*) AS cnt, COALESCE(SUM(refund_gross_tiyin), 0) AS gross
                FROM pos_sale_returns WHERE created_at >= :from AND created_at < :to GROUP BY type""", p)
                .query((rs, i) -> Map.entry(rs.getString("type"), new long[]{rs.getLong("cnt"), rs.getLong("gross")}))
                .list().forEach(e -> map.put(e.getKey(), e.getValue()));
        return map;
    }

    public Map<PaymentMethod, Long> paymentsByMethod(Period p) {
        return byMethod("""
                SELECT x.method, SUM(x.amount_tiyin) AS amount FROM pos_payments x JOIN pos_sales s ON s.id = x.sale_id
                WHERE s.created_at >= :from AND s.created_at < :to GROUP BY x.method""", p);
    }

    public Map<PaymentMethod, Long> refundsByMethod(Period p) {
        return byMethod("""
                SELECT x.method, SUM(x.amount_tiyin) AS amount FROM pos_refund_payments x JOIN pos_sale_returns r ON r.id = x.return_id
                WHERE r.created_at >= :from AND r.created_at < :to GROUP BY x.method""", p);
    }

    /** Cashback daftari: tur → yig'indi (chiqimlar manfiy) */
    public Map<String, Long> cashbackByType(Period p) {
        Map<String, Long> map = new HashMap<>();
        sql("""
                SELECT type, SUM(amount_tiyin) AS amount FROM pos_cashback_ledger
                WHERE created_at >= :from AND created_at < :to GROUP BY type""", p)
                .query((rs, i) -> Map.entry(rs.getString("type"), rs.getLong("amount"))).list()
                .forEach(e -> map.put(e.getKey(), e.getValue()));
        return map;
    }

    public List<ProductSales> productSales(Period p, int limit) {
        return sql("SELECT pid, MAX(name) AS name, SUM(sold_qty) AS sold, SUM(returned_qty) AS returned, SUM(revenue) AS revenue FROM ("
                + LINES_SQL + ") t GROUP BY pid ORDER BY SUM(sold_qty) - SUM(returned_qty) DESC, SUM(revenue) DESC, MAX(name), pid LIMIT :limit", p)
                .param("limit", limit)
                .query((rs, i) -> {
                    int sold = rs.getInt("sold"), returned = rs.getInt("returned");
                    return new ProductSales(rs.getLong("pid"), rs.getString("name"), sold, returned, sold - returned, rs.getLong("revenue"));
                }).list();
    }

    public List<ProfitRow> productProfit(Period p) {
        return sql("""
                SELECT pid, MAX(name) AS name, SUM(sold_qty) - SUM(returned_qty) AS net_qty,
                       COALESCE(SUM(CASE WHEN cost IS NOT NULL THEN revenue END), 0) AS known_revenue,
                       COALESCE(SUM(cost), 0) AS cost,
                       COALESCE(SUM(CASE WHEN cost IS NULL THEN revenue END), 0) AS unknown_revenue,
                       COALESCE(SUM(write_off), 0) AS write_off
                FROM (""" + LINES_SQL + """
                ) t GROUP BY pid
                ORDER BY COALESCE(SUM(CASE WHEN cost IS NOT NULL THEN revenue END), 0) - COALESCE(SUM(cost), 0) DESC, MAX(name), pid""", p)
                .query((rs, i) -> {
                    long known = rs.getLong("known_revenue"), cost = rs.getLong("cost");
                    return new ProfitRow(rs.getLong("pid"), rs.getString("name"), rs.getInt("net_qty"), known, cost,
                            rs.getLong("unknown_revenue"), rs.getLong("write_off"), known - cost);
                }).list();
    }

    public List<CashierSales> byCashier(Period p) {
        return sql("""
                SELECT u.id, u.full_name,
                       COALESCE(s.cnt, 0) AS sales_cnt, COALESCE(s.total, 0) AS sales_total, COALESCE(s.manual, 0) AS manual,
                       COALESCE(r.cnt, 0) AS returns_cnt, COALESCE(r.gross, 0) AS returns_gross
                FROM pos_users u
                LEFT JOIN (SELECT cashier_id, COUNT(*) AS cnt, SUM(total_tiyin) AS total, SUM(manual_discount_tiyin) AS manual
                           FROM pos_sales WHERE created_at >= :from AND created_at < :to GROUP BY cashier_id) s ON s.cashier_id = u.id
                LEFT JOIN (SELECT cashier_id, COUNT(*) AS cnt, SUM(refund_gross_tiyin) AS gross
                           FROM pos_sale_returns WHERE created_at >= :from AND created_at < :to GROUP BY cashier_id) r ON r.cashier_id = u.id
                WHERE s.cnt IS NOT NULL OR r.cnt IS NOT NULL
                ORDER BY COALESCE(s.total, 0) DESC, u.full_name, u.id""", p)
                .query((rs, i) -> {
                    long total = rs.getLong("sales_total"), gross = rs.getLong("returns_gross");
                    return new CashierSales(rs.getLong("id"), rs.getString("full_name"), rs.getInt("sales_cnt"), total,
                            rs.getLong("manual"), rs.getInt("returns_cnt"), gross, total - gross);
                }).list();
    }

    private Map<PaymentMethod, Long> byMethod(String sql, Period p) {
        Map<PaymentMethod, Long> map = new EnumMap<>(PaymentMethod.class);
        sql(sql, p).query((rs, i) -> Map.entry(PaymentMethod.valueOf(rs.getString("method")), rs.getLong("amount"))).list()
                .forEach(e -> map.put(e.getKey(), e.getValue()));
        return map;
    }
}
