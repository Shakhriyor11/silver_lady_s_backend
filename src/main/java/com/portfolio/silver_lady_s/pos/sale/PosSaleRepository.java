package com.portfolio.silver_lady_s.pos.sale;

import com.portfolio.silver_lady_s.exception.NotFoundException;
import com.portfolio.silver_lady_s.pos.domain.Checkout;
import com.portfolio.silver_lady_s.pos.domain.ManualDiscount;
import com.portfolio.silver_lady_s.pos.domain.PaymentMethod;
import com.portfolio.silver_lady_s.pos.domain.QuoteLine;
import com.portfolio.silver_lady_s.pos.domain.SaleQuote;
import com.portfolio.silver_lady_s.pos.sale.PosSaleDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** pos_sales, pos_sale_items, pos_payments, pos_receipt_counters, pos_cash_movements, pos_stock_movements (faqat qo'shiladi) */
@Repository
@RequiredArgsConstructor
public class PosSaleRepository {

    /** Qayta yuborishni solishtirish uchun saqlangan sotuvning asosiy qismi */
    public record SavedSale(long id, UUID uuid, long cashierId, long customerId, long cashbackSpent,
                            String discountType, String discountValue) {
    }

    private final JdbcClient jdbc;

    public Optional<SavedSale> findByUuid(UUID uuid) {
        return jdbc.sql("""
                        SELECT id, uuid, cashier_id, customer_id, cashback_spent_tiyin, manual_discount_type, manual_discount_value
                        FROM pos_sales WHERE uuid = :uuid""")
                .param("uuid", uuid)
                .query((rs, i) -> new SavedSale(rs.getLong("id"), rs.getObject("uuid", UUID.class), rs.getLong("cashier_id"),
                        rs.getLong("customer_id"), rs.getLong("cashback_spent_tiyin"),
                        rs.getString("manual_discount_type"), rs.getString("manual_discount_value")))
                .optional();
    }

    /** Mijoz qatorini qulflaydi (cashback balansi bo'yicha parallel sotuvlar ketma-ket bo'lishi uchun) */
    public void lockCustomer(long customerId) {
        jdbc.sql("SELECT id FROM pos_customers WHERE id = :id FOR UPDATE").param("id", customerId)
                .query(Long.class).optional()
                .orElseThrow(() -> new NotFoundException("Mijoz topilmadi"));
    }

    public Optional<Long> openShiftId(long cashierId) {
        // FOR SHARE: smena yopilayotgan bo'lsa (FOR UPDATE) kutadi va yopilgach "ochiq smena yo'q" ko'radi — yopilgan smenaga naqd tushmaydi
        return jdbc.sql("SELECT id FROM pos_shifts WHERE cashier_id = :c AND status = 'OPEN' FOR SHARE").param("c", cashierId)
                .query(Long.class).optional();
    }

    /** Yil bo'yicha keyingi chek raqami (2026-000001). Tranzaksiya bekor bo'lsa raqam ham qaytadi — bo'shliq bo'lmaydi. */
    public String nextReceiptNo(int year) {
        long next = jdbc.sql("""
                        INSERT INTO pos_receipt_counters (year, last_no) VALUES (:year, 1)
                        ON CONFLICT (year) DO UPDATE SET last_no = pos_receipt_counters.last_no + 1
                        RETURNING last_no""")
                .param("year", year).query(Long.class).single();
        return String.format("%d-%06d", year, next);
    }

    public long insertSale(UUID uuid, String receiptNo, long cashierId, long customerId, Long shiftId, Checkout checkout,
                           long change, Instant clientCreatedAt, Instant at) {
        SaleQuote quote = checkout.sale();
        ManualDiscount d = quote.discount();
        return jdbc.sql("""
                        INSERT INTO pos_sales (uuid, receipt_no, cashier_id, customer_id, shift_id, subtotal_tiyin, site_discount_tiyin,
                                               manual_discount_type, manual_discount_value, manual_discount_tiyin, total_tiyin, change_tiyin,
                                               cashback_spent_tiyin, cashback_base_tiyin, cashback_percent, cashback_earned_tiyin,
                                               cashback_balance_before_tiyin, offline, client_created_at, created_at)
                        VALUES (:uuid, :receiptNo, :cashierId, :customerId, :shiftId, :subtotal, :site,
                                :discountType, :discountValue, :manual, :total, :change,
                                :cbSpent, :cbBase, :cbPercent, :cbEarned, :cbBefore, FALSE, :clientAt, :at)
                        RETURNING id""")
                .param("uuid", uuid).param("receiptNo", receiptNo).param("cashierId", cashierId).param("customerId", customerId)
                .param("shiftId", shiftId)
                .param("subtotal", quote.subtotal().tiyin()).param("site", quote.siteDiscount().tiyin())
                .param("discountType", d.type() == ManualDiscount.Type.NONE ? null : d.type().name())
                .param("discountValue", d.storedValue())
                .param("manual", quote.manualDiscount().tiyin()).param("total", quote.total().tiyin()).param("change", change)
                .param("cbSpent", checkout.cashbackSpent().tiyin()).param("cbBase", checkout.amountDue().tiyin())
                .param("cbPercent", checkout.cashbackPercent().stripTrailingZeros().toPlainString())
                .param("cbEarned", checkout.cashbackEarned().tiyin()).param("cbBefore", checkout.customerBalance().tiyin())
                .param("clientAt", clientCreatedAt == null ? null : Timestamp.from(clientCreatedAt), java.sql.Types.TIMESTAMP)
                .param("at", Timestamp.from(at))
                .query(Long.class).single();
    }

    public void insertItem(long saleId, int lineNo, QuoteLine line, long productId, Long sizeEntryId, Long unitCostTiyin,
                           long cashbackSpent, long cashbackEarned) {
        jdbc.sql("""
                        INSERT INTO pos_sale_items (sale_id, line_no, product_id, size_entry_id, product_name, sku, size_label, qty,
                                                    unit_price_tiyin, unit_site_discount_tiyin, unit_cost_tiyin, line_subtotal_tiyin,
                                                    line_site_discount_tiyin, line_manual_discount_tiyin, line_total_tiyin,
                                                    line_cashback_spent_tiyin, line_cashback_earned_tiyin)
                        VALUES (:saleId, :lineNo, :productId, :sizeEntryId, :name, :sku, :size, :qty, :unitPrice, :unitSite, :cost,
                                :subtotal, :site, :manual, :total, :cbSpent, :cbEarned)""")
                .param("saleId", saleId).param("lineNo", lineNo).param("productId", productId).param("sizeEntryId", sizeEntryId)
                .param("name", line.name()).param("sku", line.sku()).param("size", line.sizeLabel()).param("qty", line.qty())
                .param("unitPrice", line.unitPrice().tiyin()).param("unitSite", line.unitSiteDiscount().tiyin())
                .param("cost", unitCostTiyin)
                .param("subtotal", line.lineSubtotal().tiyin()).param("site", line.lineSiteDiscount().tiyin())
                .param("manual", line.lineManualDiscount().tiyin()).param("total", line.lineTotal().tiyin())
                .param("cbSpent", cashbackSpent).param("cbEarned", cashbackEarned)
                .update();
    }

    public void insertPayment(long saleId, String method, long amount, Long tendered) {
        jdbc.sql("INSERT INTO pos_payments (sale_id, method, amount_tiyin, tendered_tiyin) VALUES (:s, :m, :a, :t)")
                .param("s", saleId).param("m", method).param("a", amount).param("t", tendered).update();
    }

    public void insertCashMovement(long shiftId, String type, long amount, long saleId, Instant at) {
        jdbc.sql("INSERT INTO pos_cash_movements (shift_id, type, amount_tiyin, sale_id, created_at) VALUES (:sh, :t, :a, :s, :at)")
                .param("sh", shiftId).param("t", type).param("a", amount).param("s", saleId).param("at", Timestamp.from(at)).update();
    }

    public void insertStockMovement(long saleId, long productId, Long sizeEntryId, int requested, int applied, int resulting, Instant at) {
        jdbc.sql("""
                        INSERT INTO pos_stock_movements (sale_id, product_id, size_entry_id, reason, requested_delta, applied_delta,
                                                         shortfall, resulting_quantity, created_at)
                        VALUES (:s, :p, :e, 'SALE', :req, :app, 0, :res, :at)""")
                .param("s", saleId).param("p", productId).param("e", sizeEntryId).param("req", requested).param("app", applied)
                .param("res", resulting).param("at", Timestamp.from(at)).update();
    }

    // ── o'qish ───────────────────────────────────────────────────────────────────────────────────────────────────
    public List<SaleLineResponse> items(long saleId) {
        return jdbc.sql("""
                        SELECT line_no, product_id, size_entry_id, product_name, sku, size_label, qty, unit_price_tiyin,
                               unit_site_discount_tiyin, line_subtotal_tiyin, line_site_discount_tiyin, line_manual_discount_tiyin,
                               line_total_tiyin, line_cashback_spent_tiyin, line_cashback_earned_tiyin
                        FROM pos_sale_items WHERE sale_id = :id ORDER BY line_no""")
                .param("id", saleId)
                .query((rs, i) -> new SaleLineResponse(rs.getInt("line_no"), rs.getLong("product_id"),
                        (Long) rs.getObject("size_entry_id"), rs.getString("product_name"), rs.getString("sku"),
                        rs.getString("size_label"), rs.getInt("qty"), rs.getLong("unit_price_tiyin"),
                        rs.getLong("unit_site_discount_tiyin"), rs.getLong("line_subtotal_tiyin"),
                        rs.getLong("line_site_discount_tiyin"), rs.getLong("line_manual_discount_tiyin"),
                        rs.getLong("line_total_tiyin"), rs.getLong("line_cashback_spent_tiyin"),
                        rs.getLong("line_cashback_earned_tiyin")))
                .list();
    }

    public List<PaymentResponse> payments(long saleId) {
        return jdbc.sql("SELECT method, amount_tiyin, tendered_tiyin FROM pos_payments WHERE sale_id = :id ORDER BY id")
                .param("id", saleId)
                .query((rs, i) -> new PaymentResponse(PaymentMethod.valueOf(rs.getString("method")),
                        rs.getLong("amount_tiyin"), (Long) rs.getObject("tendered_tiyin")))
                .list();
    }

    public SaleResponse load(long saleId, List<StockLevel> stock) {
        var base = jdbc.sql("""
                        SELECT id, uuid, receipt_no, status, created_at, cashier_id, customer_id, shift_id, subtotal_tiyin,
                               site_discount_tiyin, manual_discount_type, manual_discount_value, manual_discount_tiyin, total_tiyin,
                               change_tiyin, cashback_spent_tiyin, cashback_earned_tiyin, cashback_percent,
                               COALESCE(cashback_balance_before_tiyin, 0) AS before
                        FROM pos_sales WHERE id = :id""")
                .param("id", saleId)
                .query((rs, i) -> new SaleResponse(rs.getLong("id"), rs.getObject("uuid", UUID.class), rs.getString("receipt_no"),
                        rs.getString("status"), rs.getTimestamp("created_at").toInstant(), rs.getLong("cashier_id"),
                        rs.getLong("customer_id"), (Long) rs.getObject("shift_id"), rs.getLong("subtotal_tiyin"),
                        rs.getLong("site_discount_tiyin"),
                        new DiscountResponse(rs.getString("manual_discount_type"), rs.getString("manual_discount_value")),
                        rs.getLong("manual_discount_tiyin"), rs.getLong("total_tiyin"), rs.getLong("change_tiyin"),
                        rs.getLong("cashback_spent_tiyin"), rs.getLong("cashback_earned_tiyin"), rs.getString("cashback_percent"),
                        rs.getLong("before"),
                        rs.getLong("before") - rs.getLong("cashback_spent_tiyin") + rs.getLong("cashback_earned_tiyin"),
                        List.of(), List.of(), List.of()))
                .single();
        return new SaleResponse(base.id(), base.uuid(), base.receiptNo(), base.status(), base.createdAt(), base.cashierId(),
                base.customerId(), base.shiftId(), base.subtotal(), base.siteDiscount(), base.discount(), base.manualDiscount(),
                base.total(), base.change(), base.cashbackSpent(), base.cashbackEarned(), base.cashbackPercent(),
                base.cashbackBalanceBefore(), base.cashbackBalanceAfter(), items(saleId), payments(saleId), stock);
    }

    /** Hozirgi qoldiq: o'lchamli qatorda — o'lcham qoldig'i, aks holda mahsulot qoldig'i */
    public StockLevel currentStock(long productId, Long sizeEntryId) {
        int qty = sizeEntryId != null
                ? jdbc.sql("SELECT quantity FROM product_size_stock WHERE id = :id").param("id", sizeEntryId).query(Integer.class).single()
                : jdbc.sql("SELECT stock_quantity FROM products WHERE id = :id").param("id", productId).query(Integer.class).single();
        return new StockLevel(productId, sizeEntryId, qty);
    }

}
