package com.portfolio.silver_lady_s.pos.returns;

import com.portfolio.silver_lady_s.pos.domain.PaymentMethod;
import com.portfolio.silver_lady_s.pos.sale.PosSaleDtos.StockLevel;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Pul tiyinda. Tannarx hech bir javobda yo'q. */
public final class PosReturnDtos {

    private PosReturnDtos() {
    }

    public record VoidRequest(@NotNull UUID uuid, @Size(max = 2000) String reason) {
    }

    public record ReturnLineRequest(@NotNull Long saleItemId, @Min(1) @Max(100_000) int qty) {
    }

    public record ReturnRequest(@NotNull UUID uuid, @Size(max = 2000) String reason,
                                @NotEmpty @Size(max = 100) List<@Valid ReturnLineRequest> lines) {
    }

    public record SaleLineView(long saleItemId, String name, String sizeLabel, int qty, int returnedQty, int returnableQty, long lineTotal) {
    }

    public record PaymentView(PaymentMethod method, long amount) {
    }

    /** Qaytarish ekrani uchun sotuv: qatorlar (qancha qaytarilgan), to'lovlar, bekor qilish mumkinmi */
    public record SaleDetailsResponse(long saleId, UUID uuid, String receiptNo, String status, Instant createdAt, String cashierName,
                                      long customerId, String customerName, long total, long cashbackSpent, long cashbackEarned,
                                      List<SaleLineView> lines, List<PaymentView> payments, boolean voidable, String voidBlockedReason) {
    }

    public record RefundResponse(long returnId, UUID uuid, String type, String saleStatus, long gross, long refundMoney,
                                 List<PaymentView> refundsByMethod, long cashbackRestored, long cashbackReversed,
                                 long cashbackWithheld, boolean restocked, List<StockLevel> stock) {
    }
}
