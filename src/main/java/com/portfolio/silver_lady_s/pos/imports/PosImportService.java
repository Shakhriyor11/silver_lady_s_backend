package com.portfolio.silver_lady_s.pos.imports;

import com.portfolio.silver_lady_s.exception.BadRequestException;
import com.portfolio.silver_lady_s.pos.common.PosApiException;
import com.portfolio.silver_lady_s.pos.imports.PosImportDtos.*;
import com.portfolio.silver_lady_s.pos.settings.PosSettingsService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Eski kassa bazasini (pos.db) markaziy bazaga BIR MARTA ko'chirish (docs/02-markaziy-server.md §10).
 * <ul>
 *   <li>Faqat BO'SH server qabul qiladi (qayta import yo'q); parallel so'rovlar advisory lock bilan ketma-ketlashadi.</li>
 *   <li>Hammasi bitta tranzaksiyada. Id'lar saqlanadi, keyin sequence'lar to'g'rilanadi. Ombor qoldig'iga TEGILMAYDI:
 *       tarixiy sotuvlar sayt qoldig'ini allaqachon o'zgartirgan.</li>
 *   <li>Tekshiruv: kassa o'z bazasidan hisoblagan nazorat yig'indilari (qatorlar soni, summalar, har mijoz cashback balansi)
 *       import'dan keyin serverda qayta hisoblab solishtiriladi; bitta farq — to'liq bekor qilish.</li>
 *   <li>dryRun: hammasi bajariladi va oxirida bekor qilinadi.</li>
 * </ul>
 */
@Service
@Slf4j
public class PosImportService {

    /** Settings'da faqat shu kalitlar ko'chiriladi (printer va qurilma kalitlari kassada qoladi) */
    static final Set<String> SETTING_KEYS = Set.of("mixed_payments_enabled", "cashback_percent", "cashback_spend_enabled",
            "cashback_max_spend_percent", "cashback_expiry_days", "void_reason_required", "return_reason_required", "return_restock",
            "shift_required", "shift_opening_cash_required", "shift_closing_count_required", "shift_show_difference",
            "shift_close_report", "receipt_shop_name", "receipt_address", "receipt_phone", "receipt_footer", "receipt_website",
            "receipt_telegram");

    private static final long ADVISORY_LOCK = 7_300_200_001L;

    /** Import'dan oldin bo'sh bo'lishi shart jadvallar */
    private static final List<String> MUST_BE_EMPTY = List.of("pos_users", "pos_customers", "pos_shifts", "pos_sales", "pos_sale_returns",
            "pos_cashback_ledger", "pos_stock_movements", "pos_receipt_counters", "pos_audit_log");

    /** Identity ustunli jadvallar — import'dan keyin sequence max(id)ga o'rnatiladi */
    private static final List<String> IDENTITY_TABLES = List.of("pos_users", "pos_customers", "pos_shifts", "pos_sales", "pos_sale_items",
            "pos_payments", "pos_sale_returns", "pos_return_items", "pos_refund_payments", "pos_cash_movements", "pos_cashback_ledger",
            "pos_cashback_allocations", "pos_stock_movements", "pos_receipt_prints", "pos_audit_log");

    private final JdbcTemplate plain;
    private final NamedParameterJdbcTemplate jdbc;
    private final PosSettingsService settings;
    private final TransactionTemplate tx;

    public PosImportService(JdbcTemplate plain, PosSettingsService settings, PlatformTransactionManager txManager) {
        this.plain = plain;
        this.jdbc = new NamedParameterJdbcTemplate(plain);
        this.settings = settings;
        this.tx = new TransactionTemplate(txManager);
    }

    public Report run(Payload p, boolean dryRun, long siteAdminId) {
        validate(p);
        try {
            return tx.execute(status -> {
                plain.queryForObject("SELECT pg_advisory_xact_lock(?)", Object.class, ADVISORY_LOCK);
                requireEmptyServer();

                Map<String, Long> imported = insertAll(p);
                fixSequences();
                List<Warning> warnings = new ArrayList<>();
                Map<String, Long> sums = verify(p, imported, warnings);
                int[] cashback = verifyCashback(p);
                structuralWarnings(warnings);
                fixReceiptCounters(p, warnings);
                settings.sales(); settings.cashback(); settings.returns(); settings.shifts();   // yaroqsiz sozlama qiymati bo'lsa — to'xtaydi

                plain.update("INSERT INTO pos_audit_log (user_id, action, entity, entity_id, details) VALUES (NULL, 'POS_IMPORT', 'import', NULL, ?)",
                        (dryRun ? "sinov (dry-run), " : "") + "sayt admin id=" + siteAdminId + ", sotuvlar=" + imported.get("sales")
                                + ", mijozlar=" + imported.get("customers"));
                if (dryRun) status.setRollbackOnly();
                log.warn("POS import {}: sotuvlar={}, mijozlar={}, ogohlantirishlar={}", dryRun ? "SINOV" : "BAJARILDI",
                        imported.get("sales"), imported.get("customers"), warnings.size());
                return new Report(dryRun, !dryRun, imported, sums, cashback[0], cashback[1], warnings);
            });
        } catch (DataIntegrityViolationException e) {
            // Takroriy id/telefon/chek raqami, yo'q bo'lgan bog'lanish, CHECK buzilishi — eski baza buzuq yoki fayl tahrirlangan
            Throwable root = e.getMostSpecificCause();
            throw new PosApiException(HttpStatus.UNPROCESSABLE_ENTITY, "IMPORT_REJECTED",
                    "Ma'lumot qabul qilinmadi (hech narsa saqlanmadi): " + root.getMessage(), Map.of());
        }
    }

    // ── tekshiruvlar ───────────────────────────────────────────────────────────────────────────────────────────
    private static void validate(Payload p) {
        if (p.control().rowCounts() == null || p.control().sums() == null) throw new BadRequestException("Nazorat yig'indilari to'liq emas");
        if (list(p.users()).stream().noneMatch(u -> u.active() && u.role() == com.portfolio.silver_lady_s.pos.auth.PosRole.SUPER_ADMIN)) {
            throw new BadRequestException("Faol super-admin yo'q: import'dan keyin hech kim kira olmaydi");
        }
        if (p.control().pendingOutbox() != 0) {
            throw new PosApiException(HttpStatus.CONFLICT, "PENDING_OUTBOX",
                    "Saytga yuborilmagan ombor o'zgarishlari bor (" + p.control().pendingOutbox() + " ta). Avval yuboring, keyin ko'chiring",
                    Map.of("pendingOutbox", p.control().pendingOutbox()));
        }
    }

    private void requireEmptyServer() {
        Map<String, Object> notEmpty = new LinkedHashMap<>();
        for (String table : MUST_BE_EMPTY) {
            Long n = plain.queryForObject("SELECT count(*) FROM " + table, Long.class);
            if (n != null && n > 0) notEmpty.put(table, n);
        }
        if (!notEmpty.isEmpty()) {
            throw new PosApiException(HttpStatus.CONFLICT, "SERVER_NOT_EMPTY",
                    "Server bo'sh emas: import faqat bir marta, bo'sh bazaga bajariladi", Map.of("tables", notEmpty));
        }
    }

    // ── yozish ─────────────────────────────────────────────────────────────────────────────────────────────────
    private Map<String, Long> insertAll(Payload p) {
        Map<String, Long> n = new LinkedHashMap<>();

        // created_by o'z jadvaliga FK: avval bo'sh, keyin to'ldiriladi (id tartibiga bog'lanib qolmaslik uchun)
        n.put("users", batch("""
                INSERT INTO pos_users (id, username, password_hash, full_name, role, active, max_discount_percent, created_at, deactivated_at)
                VALUES (:id, :username, :hash, :fullName, :role, :active, :maxDiscount, :createdAt, :deactivatedAt)""", p.users(),
                u -> m().l("id", u.id()).s("username", u.username()).s("hash", u.passwordHash()).s("fullName", u.fullName())
                        .s("role", u.role().name()).b("active", u.active()).i("maxDiscount", u.maxDiscountPercent())
                        .t("createdAt", u.createdAt()).t("deactivatedAt", u.deactivatedAt()).src));
        batch("UPDATE pos_users SET created_by = :by WHERE id = :id", list(p.users()).stream().filter(u -> u.createdBy() != null).toList(),
                u -> m().l("id", u.id()).l("by", u.createdBy()).src);

        for (FieldRuleRow r : list(p.customerFieldRules())) {
            int rows = plain.update("UPDATE pos_customer_field_rules SET required = ?, show_on_receipt = ? WHERE field = ?",
                    r.required(), r.showOnReceipt(), r.field());
            if (rows != 1) throw new BadRequestException("Noma'lum mijoz maydoni: " + r.field());
        }
        if (p.settings() != null) {
            p.settings().forEach((k, v) -> {
                if (SETTING_KEYS.contains(k) && v != null) {
                    plain.update("INSERT INTO pos_settings (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = now()", k, v);
                }
            });
        }

        n.put("customers", batch("""
                INSERT INTO pos_customers (id, phone, full_name, birth_date, gender, note, created_by, created_at, updated_by, updated_at)
                VALUES (:id, :phone, :fullName, :birthDate, :gender, :note, :createdBy, :createdAt, :updatedBy, :updatedAt)""", p.customers(),
                c -> m().l("id", c.id()).s("phone", c.phone()).s("fullName", c.fullName()).d("birthDate", c.birthDate()).s("gender", c.gender())
                        .s("note", c.note()).l("createdBy", c.createdBy()).t("createdAt", c.createdAt()).l("updatedBy", c.updatedBy())
                        .t("updatedAt", c.updatedAt()).src));

        n.put("shifts", batch("""
                INSERT INTO pos_shifts (id, cashier_id, status, opened_at, opening_cash_tiyin, closed_at, closed_by, expected_cash_tiyin,
                                        counted_cash_tiyin, difference_tiyin, note)
                VALUES (:id, :cashierId, :status, :openedAt, :opening, :closedAt, :closedBy, :expected, :counted, :difference, :note)""", p.shifts(),
                s -> m().l("id", s.id()).l("cashierId", s.cashierId()).s("status", s.status()).t("openedAt", s.openedAt())
                        .l("opening", s.openingCashTiyin()).t("closedAt", s.closedAt()).l("closedBy", s.closedBy())
                        .l("expected", s.expectedCashTiyin()).l("counted", s.countedCashTiyin()).l("difference", s.differenceTiyin())
                        .s("note", s.note()).src));

        n.put("sales", batch("""
                INSERT INTO pos_sales (id, uuid, receipt_no, cashier_id, customer_id, shift_id, status, subtotal_tiyin, site_discount_tiyin,
                    manual_discount_type, manual_discount_value, manual_discount_tiyin, total_tiyin, change_tiyin, cashback_spent_tiyin,
                    cashback_base_tiyin, cashback_percent, cashback_earned_tiyin, cashback_balance_before_tiyin, created_at)
                VALUES (:id, :uuid, :receiptNo, :cashierId, :customerId, :shiftId, :status, :subtotal, :site, :mType, :mValue, :manual,
                    :total, :change, :cbSpent, :cbBase, :cbPercent, :cbEarned, :cbBefore, :createdAt)""", p.sales(),
                s -> m().l("id", s.id()).u("uuid", s.uuid()).s("receiptNo", s.receiptNo()).l("cashierId", s.cashierId())
                        .l("customerId", s.customerId()).l("shiftId", s.shiftId()).s("status", s.status()).l("subtotal", s.subtotalTiyin())
                        .l("site", s.siteDiscountTiyin()).s("mType", s.manualDiscountType()).s("mValue", s.manualDiscountValue())
                        .l("manual", s.manualDiscountTiyin()).l("total", s.totalTiyin()).l("change", s.changeTiyin())
                        .l("cbSpent", s.cashbackSpentTiyin()).l("cbBase", s.cashbackBaseTiyin()).s("cbPercent", s.cashbackPercent())
                        .l("cbEarned", s.cashbackEarnedTiyin()).l("cbBefore", s.cashbackBalanceBeforeTiyin()).t("createdAt", s.createdAt()).src));

        n.put("saleItems", batch("""
                INSERT INTO pos_sale_items (id, sale_id, line_no, product_id, size_entry_id, product_name, sku, size_label, qty, unit_price_tiyin,
                    unit_site_discount_tiyin, unit_cost_tiyin, line_subtotal_tiyin, line_site_discount_tiyin, line_manual_discount_tiyin,
                    line_total_tiyin, line_cashback_spent_tiyin, line_cashback_earned_tiyin)
                VALUES (:id, :saleId, :lineNo, :productId, :sizeId, :name, :sku, :size, :qty, :price, :unitSite, :unitCost, :subtotal,
                    :lineSite, :lineManual, :lineTotal, :cbSpent, :cbEarned)""", p.saleItems(),
                i -> m().l("id", i.id()).l("saleId", i.saleId()).i("lineNo", i.lineNo()).l("productId", i.productId()).l("sizeId", i.sizeEntryId())
                        .s("name", i.productName()).s("sku", i.sku()).s("size", i.sizeLabel()).i("qty", i.qty()).l("price", i.unitPriceTiyin())
                        .l("unitSite", i.unitSiteDiscountTiyin()).l("unitCost", i.unitCostTiyin()).l("subtotal", i.lineSubtotalTiyin())
                        .l("lineSite", i.lineSiteDiscountTiyin()).l("lineManual", i.lineManualDiscountTiyin()).l("lineTotal", i.lineTotalTiyin())
                        .l("cbSpent", i.lineCashbackSpentTiyin()).l("cbEarned", i.lineCashbackEarnedTiyin()).src));

        n.put("payments", batch("""
                INSERT INTO pos_payments (id, sale_id, method, amount_tiyin, tendered_tiyin) VALUES (:id, :saleId, :method, :amount, :tendered)""",
                p.payments(), x -> m().l("id", x.id()).l("saleId", x.saleId()).s("method", x.method().name()).l("amount", x.amountTiyin())
                        .l("tendered", x.tenderedTiyin()).src));

        n.put("returns", batch("""
                INSERT INTO pos_sale_returns (id, uuid, sale_id, type, cashier_id, shift_id, reason, refund_gross_tiyin, refund_money_tiyin,
                    cashback_restored_tiyin, cashback_reversed_tiyin, cashback_withheld_tiyin, restocked, created_at)
                VALUES (:id, :uuid, :saleId, :type, :cashierId, :shiftId, :reason, :gross, :money, :restored, :reversed, :withheld, :restocked, :createdAt)""",
                p.returns(), r -> m().l("id", r.id()).u("uuid", r.uuid()).l("saleId", r.saleId()).s("type", r.type()).l("cashierId", r.cashierId())
                        .l("shiftId", r.shiftId()).s("reason", r.reason()).l("gross", r.refundGrossTiyin()).l("money", r.refundMoneyTiyin())
                        .l("restored", r.cashbackRestoredTiyin()).l("reversed", r.cashbackReversedTiyin()).l("withheld", r.cashbackWithheldTiyin())
                        .b("restocked", r.restocked()).t("createdAt", r.createdAt()).src));

        n.put("returnItems", batch("""
                INSERT INTO pos_return_items (id, return_id, sale_item_id, qty, refund_tiyin, cost_tiyin, cashback_spent_tiyin, cashback_earned_tiyin)
                VALUES (:id, :returnId, :itemId, :qty, :refund, :cost, :cbSpent, :cbEarned)""", p.returnItems(),
                r -> m().l("id", r.id()).l("returnId", r.returnId()).l("itemId", r.saleItemId()).i("qty", r.qty()).l("refund", r.refundTiyin())
                        .l("cost", r.costTiyin()).l("cbSpent", r.cashbackSpentTiyin()).l("cbEarned", r.cashbackEarnedTiyin()).src));

        n.put("refundPayments", batch("""
                INSERT INTO pos_refund_payments (id, return_id, method, amount_tiyin) VALUES (:id, :returnId, :method, :amount)""", p.refundPayments(),
                r -> m().l("id", r.id()).l("returnId", r.returnId()).s("method", r.method().name()).l("amount", r.amountTiyin()).src));

        n.put("cashMovements", batch("""
                INSERT INTO pos_cash_movements (id, shift_id, type, amount_tiyin, sale_id, return_id, created_at)
                VALUES (:id, :shiftId, :type, :amount, :saleId, :returnId, :createdAt)""", p.cashMovements(),
                c -> m().l("id", c.id()).l("shiftId", c.shiftId()).s("type", c.type()).l("amount", c.amountTiyin()).l("saleId", c.saleId())
                        .l("returnId", c.returnId()).t("createdAt", c.createdAt()).src));

        n.put("cashbackLedger", batch("""
                INSERT INTO pos_cashback_ledger (id, customer_id, type, amount_tiyin, sale_id, return_id, expires_at, created_by, created_at, note)
                VALUES (:id, :customerId, :type, :amount, :saleId, :returnId, :expiresAt, :createdBy, :createdAt, :note)""", p.cashbackLedger(),
                l -> m().l("id", l.id()).l("customerId", l.customerId()).s("type", l.type()).l("amount", l.amountTiyin()).l("saleId", l.saleId())
                        .l("returnId", l.returnId()).t("expiresAt", l.expiresAt()).l("createdBy", l.createdBy()).t("createdAt", l.createdAt())
                        .s("note", l.note()).src));

        n.put("cashbackAllocations", batch("""
                INSERT INTO pos_cashback_allocations (id, consumer_id, lot_id, amount_tiyin) VALUES (:id, :consumerId, :lotId, :amount)""",
                p.cashbackAllocations(), a -> m().l("id", a.id()).l("consumerId", a.consumerId()).l("lotId", a.lotId()).l("amount", a.amountTiyin()).src));

        n.put("stockMovements", batch("""
                INSERT INTO pos_stock_movements (id, sale_id, return_id, product_id, size_entry_id, reason, requested_delta, applied_delta,
                    shortfall, resulting_quantity, created_at)
                VALUES (:id, :saleId, :returnId, :productId, :sizeId, :reason, :requested, :applied, :shortfall, :resulting, :createdAt)""",
                p.stockMovements(), s -> m().l("id", s.id()).l("saleId", s.saleId()).l("returnId", s.returnId()).l("productId", s.productId())
                        .l("sizeId", s.sizeEntryId()).s("reason", s.reason()).i("requested", s.requestedDelta()).i("applied", s.appliedDelta())
                        .i("shortfall", s.shortfall()).i("resulting", s.resultingQuantity()).t("createdAt", s.createdAt()).src));

        n.put("receiptPrints", batch("""
                INSERT INTO pos_receipt_prints (id, sale_id, copy, printer, success, error, printed_by, printed_at)
                VALUES (:id, :saleId, :copy, :printer, :success, :error, :by, :at)""", p.receiptPrints(),
                r -> m().l("id", r.id()).l("saleId", r.saleId()).b("copy", r.copy()).s("printer", r.printer()).b("success", r.success())
                        .s("error", r.error()).l("by", r.printedBy()).t("at", r.printedAt()).src));

        n.put("receiptCounters", batch("INSERT INTO pos_receipt_counters (year, last_no) VALUES (:year, :lastNo)", p.receiptCounters(),
                r -> m().i("year", r.year()).l("lastNo", r.lastNo()).src));

        n.put("audit", batch("""
                INSERT INTO pos_audit_log (id, user_id, action, entity, entity_id, details, created_at)
                VALUES (:id, :userId, :action, :entity, :entityId, :details, :createdAt)""", p.audit(),
                a -> m().l("id", a.id()).l("userId", a.userId()).s("action", a.action()).s("entity", a.entity()).l("entityId", a.entityId())
                        .s("details", a.details()).t("createdAt", a.createdAt()).src));
        return n;
    }

    private void fixSequences() {
        for (String t : IDENTITY_TABLES) {
            plain.queryForObject("SELECT setval(pg_get_serial_sequence('" + t + "', 'id'), GREATEST(COALESCE(max(id), 1), 1), max(id) IS NOT NULL) FROM " + t,
                    Long.class);
        }
    }

    // ── tekshirish ─────────────────────────────────────────────────────────────────────────────────────────────
    /** @return serverda hisoblangan yig'indilar */
    private Map<String, Long> verify(Payload p, Map<String, Long> imported, List<Warning> warnings) {
        List<String> mismatches = new ArrayList<>();
        Control c = p.control();

        // qatorlar soni: kassa bazasidagi = serverda saqlangan = yuborilgan (uchalasi ham)
        Map<String, String> tables = new LinkedHashMap<>();
        tables.put("users", "pos_users"); tables.put("customers", "pos_customers"); tables.put("shifts", "pos_shifts");
        tables.put("sales", "pos_sales"); tables.put("saleItems", "pos_sale_items"); tables.put("payments", "pos_payments");
        tables.put("returns", "pos_sale_returns"); tables.put("returnItems", "pos_return_items"); tables.put("refundPayments", "pos_refund_payments");
        tables.put("cashMovements", "pos_cash_movements"); tables.put("cashbackLedger", "pos_cashback_ledger");
        tables.put("cashbackAllocations", "pos_cashback_allocations"); tables.put("stockMovements", "pos_stock_movements");
        tables.put("receiptPrints", "pos_receipt_prints"); tables.put("receiptCounters", "pos_receipt_counters"); tables.put("audit", "pos_audit_log");
        tables.forEach((key, table) -> {
            long actual = plain.queryForObject("SELECT count(*) FROM " + table + ("pos_audit_log".equals(table) ? " WHERE action <> 'POS_IMPORT'" : ""), Long.class);
            Long expected = c.rowCounts().get(key);
            if (expected == null) mismatches.add(key + ": kassa soni yuborilmagan");
            else if (expected != actual) mismatches.add(key + ": kassada " + expected + ", serverda " + actual);
            if (imported.get(key) != actual) mismatches.add(key + ": yuborilgan " + imported.get(key) + ", saqlangan " + actual);
        });

        Map<String, Long> sums = new LinkedHashMap<>();
        sums.put("salesTotal", sum("SELECT COALESCE(SUM(total_tiyin), 0) FROM pos_sales"));
        sums.put("saleItemsTotal", sum("SELECT COALESCE(SUM(line_total_tiyin), 0) FROM pos_sale_items"));
        sums.put("paymentsTotal", sum("SELECT COALESCE(SUM(amount_tiyin), 0) FROM pos_payments"));
        sums.put("returnsGross", sum("SELECT COALESCE(SUM(refund_gross_tiyin), 0) FROM pos_sale_returns"));
        sums.put("refundPaymentsTotal", sum("SELECT COALESCE(SUM(amount_tiyin), 0) FROM pos_refund_payments"));
        sums.put("cashMovementsTotal", sum("SELECT COALESCE(SUM(amount_tiyin), 0) FROM pos_cash_movements"));
        sums.put("cashbackLedgerTotal", sum("SELECT COALESCE(SUM(amount_tiyin), 0) FROM pos_cashback_ledger"));
        sums.forEach((k, actual) -> {
            Long expected = c.sums().get(k);
            if (expected == null) mismatches.add(k + ": kassa summasi yuborilmagan");
            else if (expected.longValue() != actual) mismatches.add(k + ": kassada " + expected + ", serverda " + actual);
        });

        if (!mismatches.isEmpty()) throw verificationFailed(mismatches);
        return sums;
    }

    /** Har mijozning cashback balansi (asOf paytida) kassadagi bilan bir xil bo'lishi shart. @return [balansli mijozlar, umumiy balans] */
    private int[] verifyCashback(Payload p) {
        Map<Long, Long> server = new TreeMap<>();
        plain.query("""
                SELECT l.customer_id, SUM(l.amount_tiyin - COALESCE((SELECT SUM(a.amount_tiyin) FROM pos_cashback_allocations a WHERE a.lot_id = l.id), 0)) AS bal
                FROM pos_cashback_ledger l
                WHERE l.type IN ('EARN', 'RESTORE_SPEND') AND (l.expires_at IS NULL OR l.expires_at > ?)
                GROUP BY l.customer_id""", rs -> {
            long bal = rs.getLong("bal");
            if (bal != 0) server.put(rs.getLong("customer_id"), bal);
        }, Timestamp.from(p.asOf()));

        Map<Long, Long> client = new TreeMap<>();
        if (p.control().cashbackBalances() != null) p.control().cashbackBalances().forEach((k, v) -> { if (v != 0) client.put(k, v); });

        Set<Long> all = new TreeSet<>(server.keySet());
        all.addAll(client.keySet());
        List<String> mismatches = new ArrayList<>();
        for (Long id : all) {
            long a = client.getOrDefault(id, 0L), b = server.getOrDefault(id, 0L);
            if (a != b && mismatches.size() < 50) mismatches.add("mijoz " + id + " cashback balansi: kassada " + a + ", serverda " + b);
        }
        if (!mismatches.isEmpty()) throw verificationFailed(mismatches);
        return new int[]{server.size(), (int) Math.min(Integer.MAX_VALUE, server.values().stream().mapToLong(Long::longValue).sum())};
    }

    private static PosApiException verificationFailed(List<String> mismatches) {
        return new PosApiException(HttpStatus.UNPROCESSABLE_ENTITY, "IMPORT_VERIFICATION_FAILED",
                "Nazorat yig'indilari mos kelmadi — hech narsa saqlanmadi", Map.of("mismatches", mismatches));
    }

    /** Eski ma'lumotdagi mantiqiy nomuvofiqliklar: import to'xtamaydi, lekin egasiga ko'rsatiladi */
    private void structuralWarnings(List<Warning> out) {
        warn(out, "SALE_ITEMS_TOTAL", "Chek summasi qatorlar yig'indisiga teng emas", """
                SELECT s.id FROM pos_sales s WHERE s.total_tiyin <> (SELECT COALESCE(SUM(i.line_total_tiyin), 0) FROM pos_sale_items i WHERE i.sale_id = s.id)""");
        warn(out, "SALE_PAYMENTS_TOTAL", "To'lovlar + cashback chek summasiga teng emas", """
                SELECT s.id FROM pos_sales s
                WHERE s.total_tiyin <> s.cashback_spent_tiyin + (SELECT COALESCE(SUM(x.amount_tiyin), 0) FROM pos_payments x WHERE x.sale_id = s.id)""");
        warn(out, "RETURN_ITEMS_TOTAL", "Qaytarish summasi qatorlar yig'indisiga teng emas", """
                SELECT r.id FROM pos_sale_returns r WHERE r.refund_gross_tiyin <> (SELECT COALESCE(SUM(i.refund_tiyin), 0) FROM pos_return_items i WHERE i.return_id = r.id)""");
        warn(out, "REFUND_PAYMENTS_TOTAL", "Qaytarilgan pul to'lov turlari yig'indisiga teng emas", """
                SELECT r.id FROM pos_sale_returns r WHERE r.refund_money_tiyin <> (SELECT COALESCE(SUM(x.amount_tiyin), 0) FROM pos_refund_payments x WHERE x.return_id = r.id)""");
        warn(out, "SHIFT_CASH", "Yopilgan smenaning kutilgan naqdi kassa harakatlari yig'indisiga teng emas", """
                SELECT s.id FROM pos_shifts s WHERE s.status = 'CLOSED'
                  AND s.expected_cash_tiyin <> (SELECT COALESCE(SUM(m.amount_tiyin), 0) FROM pos_cash_movements m WHERE m.shift_id = s.id)""");
    }

    private void warn(List<Warning> out, String code, String message, String idsSql) {
        List<Long> ids = plain.queryForList(idsSql + " ORDER BY 1", Long.class);
        if (!ids.isEmpty()) out.add(new Warning(code, message, ids.size(), ids.stream().limit(20).toList()));
    }

    /** Kassa hisoblagichi chek raqamlaridan orqada qolgan bo'lsa (buzuq baza), yangi chek eski raqamni takrorlamasligi uchun ko'tariladi */
    private void fixReceiptCounters(Payload p, List<Warning> warnings) {
        List<Long> years = new ArrayList<>();
        plain.query("""
                SELECT split_part(receipt_no, '-', 1)::int AS y, max(split_part(receipt_no, '-', 2)::bigint) AS mx
                FROM pos_sales WHERE receipt_no ~ '^[0-9]{4}-[0-9]+$' GROUP BY 1""", rs -> {
            int year = rs.getInt("y");
            long max = rs.getLong("mx");
            int changed = plain.update("""
                    INSERT INTO pos_receipt_counters (year, last_no) VALUES (?, ?)
                    ON CONFLICT (year) DO UPDATE SET last_no = EXCLUDED.last_no WHERE pos_receipt_counters.last_no < EXCLUDED.last_no""", year, max);
            if (changed > 0) years.add((long) year);
        });
        if (!years.isEmpty()) {
            warnings.add(new Warning("RECEIPT_COUNTER_RAISED", "Chek hisoblagichi mavjud raqamlardan orqada edi — ko'tarildi (yillar)", years.size(), years));
        }
    }

    // ── yordamchilar ───────────────────────────────────────────────────────────────────────────────────────────
    private <T> long batch(String sql, List<T> rows, Function<T, SqlParameterSource> map) {
        List<T> list = list(rows);
        if (list.isEmpty()) return 0;
        jdbc.batchUpdate(sql, list.stream().map(map).toArray(SqlParameterSource[]::new));
        return list.size();
    }

    private long sum(String sql) {
        Long v = plain.queryForObject(sql, Long.class);
        return v == null ? 0 : v;
    }

    private static <T> List<T> list(List<T> l) {
        return l == null ? List.of() : l;
    }

    private static M m() {
        return new M();
    }

    /** Tiplangan parametrlar (null ham to'g'ri turda yuboriladi) */
    private static final class M {
        final MapSqlParameterSource src = new MapSqlParameterSource();

        M l(String n, Long v) { src.addValue(n, v, Types.BIGINT); return this; }
        M l(String n, long v) { src.addValue(n, v, Types.BIGINT); return this; }
        M i(String n, Integer v) { src.addValue(n, v, Types.INTEGER); return this; }
        M s(String n, String v) { src.addValue(n, v, Types.VARCHAR); return this; }
        M b(String n, boolean v) { src.addValue(n, v, Types.BOOLEAN); return this; }
        M t(String n, java.time.Instant v) { src.addValue(n, v == null ? null : Timestamp.from(v), Types.TIMESTAMP); return this; }
        M d(String n, java.time.LocalDate v) { src.addValue(n, v == null ? null : java.sql.Date.valueOf(v), Types.DATE); return this; }
        M u(String n, java.util.UUID v) { src.addValue(n, v, Types.OTHER); return this; }
    }
}
