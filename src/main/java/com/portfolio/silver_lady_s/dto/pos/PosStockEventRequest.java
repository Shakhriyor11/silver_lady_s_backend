package com.portfolio.silver_lady_s.dto.pos;

import com.portfolio.silver_lady_s.entity.PosStockEvent;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/**
 * Bitta ombor o'zgarishi: SALE — manfiy delta, RETURN/VOID — musbat delta.
 * sizeEntryId — o'lchamli mahsulotlarda majburiy, o'lchamsizlarda null.
 */
public record PosStockEventRequest(
        @NotNull UUID eventId,
        @NotNull Long productId,
        Long sizeEntryId,
        @NotNull PosStockEvent.Reason reason,
        int delta,
        @NotNull Instant occurredAt
) {
    @AssertTrue(message = "delta must be negative for SALE and positive for RETURN/VOID")
    boolean isDeltaSignValid() {
        if (reason == null) return true;
        return reason == PosStockEvent.Reason.SALE ? delta < 0 : delta > 0;
    }
}
