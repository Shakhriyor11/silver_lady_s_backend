package com.portfolio.silver_lady_s.pos.imports;

import com.portfolio.silver_lady_s.pos.auth.PosRole;
import com.portfolio.silver_lady_s.pos.domain.PaymentMethod;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Eski kassa bazasi (SQLite pos.db) mazmuni. Id'lar saqlanadi. Pul — tiyin. Vaqt — ISO-8601 (UTC).
 * Kassa tomonidagi o'zgartirishlar: qator {@code variant_id} o'rniga {@code productId + sizeEntryId} yuboriladi, 0/1 — boolean.
 * Foydalanuvchining {@code failed_login_count/locked_until} ko'chirilmaydi (yangi tizimda yangidan boshlanadi).
 */
public final class PosImportDtos {

    private PosImportDtos() {
    }

    public record Payload(
            @NotNull Instant asOf,
            List<UserRow> users,
            List<FieldRuleRow> customerFieldRules,
            Map<String, String> settings,
            List<CustomerRow> customers,
            List<ShiftRow> shifts,
            List<SaleRow> sales,
            List<SaleItemRow> saleItems,
            List<PaymentRow> payments,
            List<ReturnRow> returns,
            List<ReturnItemRow> returnItems,
            List<RefundPaymentRow> refundPayments,
            List<CashMovementRow> cashMovements,
            List<LedgerRow> cashbackLedger,
            List<AllocationRow> cashbackAllocations,
            List<StockMovementRow> stockMovements,
            List<ReceiptPrintRow> receiptPrints,
            List<ReceiptCounterRow> receiptCounters,
            List<AuditRow> audit,
            @NotNull Control control) {
    }

    /**
     * Nazorat yig'indilari: kassa o'z SQLite bazasidan ALOHIDA so'rov bilan hisoblaydi (yuborilgan ro'yxatlardan emas).
     * Server import'dan keyin o'zi hisoblab solishtiradi; bitta farq bo'lsa hammasi bekor qilinadi.
     * rowCounts kalitlari — {@link Payload} maydonlari nomi (users, customers, sales, …).
     * sums: salesTotal, saleItemsTotal, paymentsTotal, returnsGross, refundPaymentsTotal, cashMovementsTotal, cashbackLedgerTotal.
     * cashbackBalances: mijoz id → balans ({@code asOf} paytida, muddati o'tmaganlari).
     * pendingOutbox: saytga hali yuborilmagan ombor o'zgarishlari — 0 bo'lishi shart (aks holda qoldiq ikki marta o'zgaradi).
     */
    public record Control(Map<String, Long> rowCounts, Map<String, Long> sums, long pendingOutbox, Map<Long, Long> cashbackBalances) {
    }

    public record UserRow(long id, String username, String passwordHash, String fullName, PosRole role, boolean active,
                          int maxDiscountPercent, Instant createdAt, Long createdBy, Instant deactivatedAt) {
    }

    public record FieldRuleRow(String field, boolean required, boolean showOnReceipt) {
    }

    public record CustomerRow(long id, String phone, String fullName, LocalDate birthDate, String gender, String note,
                              long createdBy, Instant createdAt, Long updatedBy, Instant updatedAt) {
    }

    public record ShiftRow(long id, long cashierId, String status, Instant openedAt, long openingCashTiyin, Instant closedAt,
                           Long closedBy, Long expectedCashTiyin, Long countedCashTiyin, Long differenceTiyin, String note) {
    }

    public record SaleRow(long id, UUID uuid, String receiptNo, long cashierId, long customerId, Long shiftId, String status,
                          long subtotalTiyin, long siteDiscountTiyin, String manualDiscountType, String manualDiscountValue,
                          long manualDiscountTiyin, long totalTiyin, long changeTiyin, long cashbackSpentTiyin,
                          long cashbackBaseTiyin, String cashbackPercent, long cashbackEarnedTiyin,
                          Long cashbackBalanceBeforeTiyin, Instant createdAt) {
    }

    public record SaleItemRow(long id, long saleId, int lineNo, long productId, Long sizeEntryId, String productName, String sku,
                              String sizeLabel, int qty, long unitPriceTiyin, long unitSiteDiscountTiyin, Long unitCostTiyin,
                              long lineSubtotalTiyin, long lineSiteDiscountTiyin, long lineManualDiscountTiyin,
                              long lineTotalTiyin, long lineCashbackSpentTiyin, long lineCashbackEarnedTiyin) {
    }

    public record PaymentRow(long id, long saleId, PaymentMethod method, long amountTiyin, Long tenderedTiyin) {
    }

    public record ReturnRow(long id, UUID uuid, long saleId, String type, long cashierId, Long shiftId, String reason,
                            long refundGrossTiyin, long refundMoneyTiyin, long cashbackRestoredTiyin, long cashbackReversedTiyin,
                            long cashbackWithheldTiyin, boolean restocked, Instant createdAt) {
    }

    public record ReturnItemRow(long id, long returnId, long saleItemId, int qty, long refundTiyin, Long costTiyin,
                                long cashbackSpentTiyin, long cashbackEarnedTiyin) {
    }

    public record RefundPaymentRow(long id, long returnId, PaymentMethod method, long amountTiyin) {
    }

    public record CashMovementRow(long id, long shiftId, String type, long amountTiyin, Long saleId, Long returnId, Instant createdAt) {
    }

    public record LedgerRow(long id, long customerId, String type, long amountTiyin, Long saleId, Long returnId, Instant expiresAt,
                            Long createdBy, Instant createdAt, String note) {
    }

    public record AllocationRow(long id, long consumerId, long lotId, long amountTiyin) {
    }

    /** appliedDelta = delta − ishora(delta) × shortfall (saytda bajarilmagan qismi ayriladi); PENDING bo'lmaydi */
    public record StockMovementRow(long id, Long saleId, Long returnId, long productId, Long sizeEntryId, String reason,
                                   int requestedDelta, int appliedDelta, int shortfall, Integer resultingQuantity, Instant createdAt) {
    }

    public record ReceiptPrintRow(long id, long saleId, boolean copy, String printer, boolean success, String error,
                                  long printedBy, Instant printedAt) {
    }

    public record ReceiptCounterRow(int year, long lastNo) {
    }

    public record AuditRow(long id, Long userId, String action, String entity, Long entityId, String details, Instant createdAt) {
    }

    // ── javob ──────────────────────────────────────────────────────────────────────────────────────────────────
    /** Hisobot. {@code warnings} — ma'lumot buzilgan joylar (import to'xtatilmaydi: eski xatolar uchun egasi to'sib qolmasin) */
    public record Report(boolean dryRun, boolean committed, Map<String, Long> imported, Map<String, Long> sums,
                         int customersWithCashback, long cashbackBalanceTotal, List<Warning> warnings) {
    }

    public record Warning(String code, String message, int count, List<Long> sampleIds) {
    }
}
