package com.portfolio.silver_lady_s.dto.pos;

import com.portfolio.silver_lady_s.entity.PosStockEvent;

import java.util.UUID;

/**
 * Hodisa natijasi. outcome:
 *  APPLIED   — qoldiq o'zgartirildi (shortfall > 0 bo'lsa, qisman: saytda yetmadi, 0 da to'xtatildi);
 *  DUPLICATE — bu eventId avval qayta ishlangan, saqlangan natija qaytarildi (qoldiq qayta o'zgarmadi);
 *  REJECTED  — qo'llab bo'lmaydi (mahsulot/o'lcham topilmadi yoki eventId boshqa ma'lumot bilan kelgan).
 */
public record PosStockEventResult(
        UUID eventId,
        Outcome outcome,
        int appliedDelta,
        int shortfall,
        Integer resultingQuantity,
        boolean lowStock,
        String message
) {
    public enum Outcome { APPLIED, DUPLICATE, REJECTED }

    public static PosStockEventResult of(PosStockEvent e, boolean duplicate, int lowStockThreshold) {
        Outcome outcome = e.getStatus() == PosStockEvent.Status.REJECTED ? Outcome.REJECTED
                : duplicate ? Outcome.DUPLICATE
                : Outcome.APPLIED;
        boolean lowStock = e.getResultingQuantity() != null && e.getResultingQuantity() <= lowStockThreshold;
        return new PosStockEventResult(e.getEventId(), outcome, e.getAppliedDelta(), e.getShortfall(),
                e.getResultingQuantity(), lowStock, e.getMessage());
    }

    public static PosStockEventResult rejected(UUID eventId, String message) {
        return new PosStockEventResult(eventId, Outcome.REJECTED, 0, 0, null, false, message);
    }
}
