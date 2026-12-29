package com.portfolio.silver_lady_s.pos.shift;

import com.portfolio.silver_lady_s.pos.domain.PaymentMethod;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** Pul tiyinda */
public final class PosShiftDtos {

    private PosShiftDtos() {
    }

    /** openingCash — null bo'lsa: sozlama talab qilsa xato, aks holda 0 */
    public record OpenRequest(Long openingCash) {
    }

    /** counted — null bo'lsa: sozlama talab qilsa xato */
    public record CloseRequest(Long counted, @Size(max = 2000) String note) {
    }

    /** Kutilgan naqd/farq: "farqni ko'rsatish" o'chiq bo'lsa kassirdan yashiriladi (null) */
    public record ShiftResponse(long id, long cashierId, String cashierName, String status, Instant openedAt, long openingCash,
                                Instant closedAt, Long expectedCash, Long countedCash, Long difference, String note) {
    }

    public record MethodAmount(PaymentMethod method, long amount) {
    }

    /**
     * X (ochiq smena) yoki Z (yopilgan) hisobot. salesTotal — cheklar jami (cashback bilan to'langan qism ham ichida);
     * cashSales — kassaga tushgan sof naqd (qaytimsiz); paymentsByMethod — to'lov turlari kesimi (cashback bundan tashqari).
     */
    public record ShiftReportResponse(long shiftId, String cashierName, String status, Instant openedAt, Instant closedAt,
                                      long openingCash, int salesCount, long salesTotal, long manualDiscounts, long cashbackSpent,
                                      long cashbackEarned, int returnsCount, int voidsCount, long refundGross,
                                      List<MethodAmount> paymentsByMethod, List<MethodAmount> refundsByMethod, long cashSales,
                                      long cashRefunds, Long expectedCash, Long countedCash, Long difference,
                                      boolean differenceHidden, String note) {
    }
}
