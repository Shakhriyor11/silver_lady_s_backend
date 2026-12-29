package com.portfolio.silver_lady_s.pos.shift;

import com.portfolio.silver_lady_s.exception.BadRequestException;
import com.portfolio.silver_lady_s.exception.NotFoundException;
import com.portfolio.silver_lady_s.pos.auth.PosActors;
import com.portfolio.silver_lady_s.pos.auth.PosRole;
import com.portfolio.silver_lady_s.pos.auth.PosUser;
import com.portfolio.silver_lady_s.pos.common.PosAuditRepository;
import com.portfolio.silver_lady_s.pos.domain.Money;
import com.portfolio.silver_lady_s.pos.shift.PosShiftDtos.*;
import com.portfolio.silver_lady_s.pos.shift.PosShiftRepository.ShiftRow;
import com.portfolio.silver_lady_s.pos.shift.PosShiftRepository.Totals;
import com.portfolio.silver_lady_s.pos.settings.PosSettings;
import com.portfolio.silver_lady_s.pos.settings.PosSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Smena: ochish (boshlang'ich naqd), yopish (sanalgan naqd, farq), X/Z hisobot. Kassir faqat o'z smenasini ko'radi/yopadi;
 * super-admin hammasini (masalan, yopilmay qolgan smenani). Sotuv va qaytarish shu kassirning ochiq smenasiga bog'lanadi.
 */
@Service
@RequiredArgsConstructor
public class PosShiftService {

    private final PosActors actors;
    private final PosSettingsService settings;
    private final PosShiftRepository repo;
    private final PosAuditRepository audit;
    private final Clock posClock;

    @Transactional(readOnly = true)
    public Optional<ShiftResponse> current(long actorId) {
        PosUser actor = actors.active(actorId);
        return repo.findOpen(actor.id()).map(s -> toResponse(s, actor));
    }

    @Transactional
    public ShiftResponse open(long actorId, OpenRequest req) {
        PosUser actor = actors.active(actorId);
        PosSettings.Shifts rules = settings.shifts();
        if (req.openingCash() == null && rules.openingCashRequired()) {
            throw new BadRequestException("Smena boshidagi naqd pul miqdorini kiriting (bo'sh bo'lsa 0)");
        }
        long cash = req.openingCash() == null ? 0 : req.openingCash();
        if (cash < 0) throw new BadRequestException("Naqd pul manfiy bo'lishi mumkin emas");
        if (repo.findOpen(actor.id()).isPresent()) throw new BadRequestException("Sizda ochiq smena bor");

        Instant now = posClock.instant();
        long id;
        try {
            id = repo.open(actor.id(), cash, now);
        } catch (DataIntegrityViolationException e) {   // parallel ikkinchi ochish: "bitta kassirda bitta ochiq smena" indeksi
            throw new BadRequestException("Sizda ochiq smena bor");
        }
        audit.log(actor.id(), "SHIFT_OPENED", "shift", id, "opening=" + Money.ofTiyin(cash));
        return toResponse(repo.find(id).orElseThrow(), actor);
    }

    @Transactional
    public ShiftReportResponse close(long actorId, long shiftId, CloseRequest req) {
        PosUser actor = actors.active(actorId);
        PosSettings.Shifts rules = settings.shifts();
        if (req.counted() == null && rules.closingCountRequired()) throw new BadRequestException("Kassadagi haqiqiy naqd pulni kiriting");
        if (req.counted() != null && req.counted() < 0) throw new BadRequestException("Naqd pul manfiy bo'lishi mumkin emas");
        String note = req.note() == null || req.note().isBlank() ? null : req.note().trim();
        if (note != null && note.length() > 500) throw new BadRequestException("Izoh 500 belgidan oshmasin");

        ShiftRow shift = repo.findForUpdate(shiftId).orElseThrow(() -> new NotFoundException("Smena topilmadi"));
        requireAccess(actor, shift);
        if (!shift.status().equals("OPEN")) throw new BadRequestException("Smena allaqachon yopilgan");

        long expected = repo.expectedCash(shiftId);
        repo.close(shiftId, actor.id(), expected, req.counted(), note, posClock.instant());
        audit.log(actor.id(), "SHIFT_CLOSED", "shift", shiftId, "expected=" + Money.ofTiyin(expected)
                + (req.counted() == null ? "" : ", counted=" + Money.ofTiyin(req.counted())
                + ", difference=" + Money.ofTiyin(req.counted() - expected)));
        return report(repo.find(shiftId).orElseThrow(), actor, rules);
    }

    @Transactional(readOnly = true)
    public ShiftReportResponse report(long actorId, long shiftId) {
        PosUser actor = actors.active(actorId);
        ShiftRow shift = repo.find(shiftId).orElseThrow(() -> new NotFoundException("Smena topilmadi"));
        requireAccess(actor, shift);
        return report(shift, actor, settings.shifts());
    }

    /** Super-admin: barcha smenalar ro'yxati */
    @Transactional(readOnly = true)
    public List<ShiftResponse> recent(long actorId, int limit) {
        PosUser admin = actors.admin(actorId);
        return repo.recent(Math.max(1, Math.min(limit, 200))).stream().map(s -> toResponse(s, admin)).toList();
    }

    private ShiftReportResponse report(ShiftRow s, PosUser actor, PosSettings.Shifts rules) {
        Totals t = repo.totals(s.id());
        long expected = s.expectedCashTiyin() != null ? s.expectedCashTiyin() : repo.expectedCash(s.id());
        boolean hide = hidesDifference(actor, rules);
        return new ShiftReportResponse(s.id(), s.cashierName(), s.status(), s.openedAt(), s.closedAt(), s.openingCashTiyin(), t.salesCount(),
                t.salesTotal(), t.manualDiscount(), t.cashbackSpent(), t.cashbackEarned(), t.returnsCount(), t.voidsCount(), t.refundGross(),
                t.payments(), t.refunds(), t.cashSales(), t.cashRefunds(), hide ? null : expected, s.countedCashTiyin(),
                hide || s.differenceTiyin() == null ? null : s.differenceTiyin(), hide, s.note(), repo.soldItems(s.id()));
    }

    private ShiftResponse toResponse(ShiftRow s, PosUser actor) {
        boolean hide = hidesDifference(actor, settings.shifts());
        return new ShiftResponse(s.id(), s.cashierId(), s.cashierName(), s.status(), s.openedAt(), s.openingCashTiyin(), s.closedAt(),
                hide ? null : s.expectedCashTiyin(), s.countedCashTiyin(), hide ? null : s.differenceTiyin(), s.note());
    }

    private static boolean hidesDifference(PosUser actor, PosSettings.Shifts rules) {
        return !rules.showDifference() && actor.role() != PosRole.SUPER_ADMIN;
    }

    private static void requireAccess(PosUser actor, ShiftRow shift) {
        if (shift.cashierId() != actor.id() && actor.role() != PosRole.SUPER_ADMIN) {
            throw new AccessDeniedException("Bu boshqa kassirning smenasi");
        }
    }
}
