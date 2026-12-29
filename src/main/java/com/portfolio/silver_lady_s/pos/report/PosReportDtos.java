package com.portfolio.silver_lady_s.pos.report;

import com.portfolio.silver_lady_s.pos.domain.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

/** Hisobot javoblari. Pul — tiyin (so'm × 100). Davr — do'kon zonasidagi kunlar, ikkala chegara kiradi. */
public final class PosReportDtos {

    private PosReportDtos() {
    }

    public record Period(LocalDate from, LocalDate to, Instant start, Instant endExclusive) {
    }

    /**
     * grossSales — davrdagi cheklar summasi (keyin bekor qilinganlari ham); returns/voids — davrda qilingan amallar (tovar summasi);
     * netSales = grossSales − returns − voids; netCash = naqd to'lovlar − naqd qaytarishlar. Cashback — majburiyat, daromad emas.
     */
    public record SalesSummary(Period period, int salesCount, long grossSales, long siteDiscounts, long manualDiscounts,
                               int returnsCount, long returnsAmount, int voidsCount, long voidsAmount, long netSales,
                               Map<PaymentMethod, Long> paymentsByMethod, Map<PaymentMethod, Long> refundsByMethod, long netCash,
                               CashbackSummary cashback) {
    }

    public record CashbackSummary(long earned, long spent, long restored, long reversed, long expired) {
    }

    public record ProductSales(long productId, String name, int soldQty, int returnedQty, int netQty, long netRevenue) {
    }

    public record CashierSales(long cashierId, String name, int salesCount, long salesTotal, long manualDiscounts,
                               int returnsCount, long returnsAmount, long net) {
    }

    /** Tannarxi noma'lum qatorlar tushumi foydaga kirmaydi (aks holda foyda oshib ko'rinardi) */
    public record ProfitRow(long productId, String name, int netQty, long knownRevenue, long cost, long unknownCostRevenue,
                            long writeOffCost, long grossProfit) {
    }

    public record ProfitSummary(Period period, long revenue, long knownRevenue, long cogs, long grossProfit, long unknownCostRevenue,
                                long writeOffCost, long cashbackEarned, BigDecimal marginPercent) {
    }
}
