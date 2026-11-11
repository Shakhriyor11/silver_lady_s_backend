package com.portfolio.silver_lady_s.dto.pos;

import com.portfolio.silver_lady_s.entity.PosStockEvent;

import java.time.Instant;
import java.util.UUID;

/** Admin ko'rib chiqishi kerak bo'lgan kassa hodisasi (saytda yetmagan yoki rad etilgan) */
public record PosStockConflictDto(
        UUID eventId,
        Long productId,
        Long sizeEntryId,
        PosStockEvent.Reason reason,
        int requestedDelta,
        int appliedDelta,
        int shortfall,
        PosStockEvent.Status status,
        String message,
        Instant occurredAt,
        Instant receivedAt
) {
    public static PosStockConflictDto from(PosStockEvent e) {
        return new PosStockConflictDto(e.getEventId(), e.getProductId(), e.getSizeEntryId(), e.getReason(),
                e.getRequestedDelta(), e.getAppliedDelta(), e.getShortfall(), e.getStatus(), e.getMessage(),
                e.getOccurredAt(), e.getReceivedAt());
    }
}
