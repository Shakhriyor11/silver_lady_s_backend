package com.portfolio.silver_lady_s.pos.sale;

import com.portfolio.silver_lady_s.pos.domain.PaymentMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Barcha pul qiymatlari TIYINDA (so'm × 100). Narx va tannarx so'rovda yo'q — server bazadan oladi. */
public final class PosSaleDtos {

    private PosSaleDtos() {
    }

    public record LineRequest(@NotNull Long productId, Long sizeEntryId, @Min(1) @Max(100_000) int qty) {
    }

    /** type: NONE | PERCENT | AMOUNT. PERCENT — percent (1..100); AMOUNT — amount (tiyin) */
    public record DiscountRequest(@NotNull DiscountType type, int percent, long amount) {
    }

    public enum DiscountType { NONE, PERCENT, AMOUNT }

    public record PaymentRequest(@NotNull PaymentMethod method, long amount, Long tendered) {
    }

    /**
     * @param uuid          kassa yaratadi; qayta yuborish xavfsiz (bir xil ma'lumotda saqlangan natija qaytadi)
     * @param expectedTotal kassir ekranda ko'rgan chek summasi; server hisobidan farq qilsa 409 PRICE_CHANGED
     * @param offline       hozircha qo'llab-quvvatlanmaydi (true bo'lsa 400)
     */
    public record SaleRequest(
            @NotNull UUID uuid,
            @NotNull Long customerId,
            Instant clientCreatedAt,
            Boolean offline,
            Long expectedTotal,
            @NotEmpty @Size(max = 100) List<@Valid LineRequest> lines,
            @Valid DiscountRequest discount,
            Long cashbackToSpend,
            @Size(max = 5) List<@Valid PaymentRequest> payments) {
    }

    /** Yozmasdan hisob (savat ekrani uchun). Mijoz ixtiyoriy — tanlanmagan bo'lsa cashback balansi 0. */
    public record QuoteRequest(
            Long customerId,
            @NotEmpty @Size(max = 100) List<@Valid LineRequest> lines,
            @Valid DiscountRequest discount,
            Long cashbackToSpend) {
    }

    // ── javoblar ─────────────────────────────────────────────────────────────────────────────────────────────────
    public record QuoteLineResponse(long productId, Long sizeEntryId, String name, String sku, String sizeLabel, int qty,
                                    long unitPrice, long unitSalePrice, long lineSubtotal, long lineSiteDiscount,
                                    long lineManualDiscount, long lineTotal, int available) {
    }

    public record QuoteResponse(List<QuoteLineResponse> lines, long subtotal, long siteDiscount, long manualDiscount, long total,
                                long cashbackSpent, long amountDue, long cashbackEarned, String cashbackPercent,
                                long customerBalance, long maxSpendable) {
    }

    public record SaleLineResponse(int lineNo, long productId, Long sizeEntryId, String name, String sku, String sizeLabel,
                                   int qty, long unitPrice, long unitSiteDiscount, long lineSubtotal, long lineSiteDiscount,
                                   long lineManualDiscount, long lineTotal, long lineCashbackSpent, long lineCashbackEarned) {
    }

    public record PaymentResponse(PaymentMethod method, long amount, Long tendered) {
    }

    public record StockLevel(long productId, Long sizeEntryId, int quantity) {
    }

    public record DiscountResponse(String type, String value) {
    }

    public record SaleResponse(
            long id, UUID uuid, String receiptNo, String status, Instant createdAt, long cashierId, long customerId, Long shiftId,
            long subtotal, long siteDiscount, DiscountResponse discount, long manualDiscount, long total, long change,
            long cashbackSpent, long cashbackEarned, String cashbackPercent, long cashbackBalanceBefore, long cashbackBalanceAfter,
            List<SaleLineResponse> lines, List<PaymentResponse> payments,
            /** Sotuvdan keyingi (qayta yuborishda — hozirgi) qoldiq: kassa lokal katalogini darhol yangilaydi */
            List<StockLevel> stock) {
    }
}
