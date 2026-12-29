package com.portfolio.silver_lady_s.pos.report;

import com.portfolio.silver_lady_s.exception.BadRequestException;
import com.portfolio.silver_lady_s.pos.auth.PosActors;
import com.portfolio.silver_lady_s.pos.common.PosTime;
import com.portfolio.silver_lady_s.pos.domain.PaymentMethod;
import com.portfolio.silver_lady_s.pos.report.PosReportDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.function.ToLongFunction;

/**
 * Hisobotlar (faqat super-admin: kassirda savdo hisobotlari ham, tannarx va foyda ham yo'q — kassa dasturidagi qoida).
 * Har metod bitta READ-ONLY tranzaksiyada: ko'rsatkichlar bir-biriga mos bo'lishi uchun bitta ulanishda o'qiladi.
 */
@Service
@RequiredArgsConstructor
public class PosReportService {

    private static final long MAX_DAYS = 3 * 366;

    private final PosActors actors;
    private final PosReportRepository repo;

    @Transactional(readOnly = true)
    public SalesSummary summary(long actorId, LocalDate from, LocalDate to) {
        actors.admin(actorId);
        Period p = period(from, to);
        long[] sales = repo.salesTotals(p);
        Map<String, long[]> returns = repo.returnTotals(p);
        long[] ret = returns.getOrDefault("RETURN", new long[]{0, 0});
        long[] voids = returns.getOrDefault("VOID", new long[]{0, 0});
        Map<PaymentMethod, Long> payments = repo.paymentsByMethod(p);
        Map<PaymentMethod, Long> refunds = repo.refundsByMethod(p);
        Map<String, Long> cb = repo.cashbackByType(p);
        long netCash = payments.getOrDefault(PaymentMethod.CASH, 0L) - refunds.getOrDefault(PaymentMethod.CASH, 0L);
        return new SalesSummary(p, (int) sales[0], sales[1], sales[2], sales[3], (int) ret[0], ret[1], (int) voids[0], voids[1],
                sales[1] - ret[1] - voids[1], payments, refunds, netCash,
                new CashbackSummary(cb.getOrDefault("EARN", 0L), -cb.getOrDefault("SPEND", 0L), cb.getOrDefault("RESTORE_SPEND", 0L),
                        -cb.getOrDefault("REVERSE_EARN", 0L), -cb.getOrDefault("EXPIRE", 0L)));
    }

    @Transactional(readOnly = true)
    public List<ProductSales> topProducts(long actorId, LocalDate from, LocalDate to, int limit) {
        actors.admin(actorId);
        return repo.productSales(period(from, to), Math.max(1, Math.min(limit, 500)));
    }

    @Transactional(readOnly = true)
    public List<CashierSales> byCashier(long actorId, LocalDate from, LocalDate to) {
        actors.admin(actorId);
        return repo.byCashier(period(from, to));
    }

    @Transactional(readOnly = true)
    public List<ProfitRow> productProfit(long actorId, LocalDate from, LocalDate to) {
        actors.admin(actorId);
        return repo.productProfit(period(from, to));
    }

    /**
     * revenue = sof savdo; cogs = Σ sotilgan × tannarx − omborga QAYTGAN tovar tannarxi; grossProfit = tannarxi ma'lum qism tushumi − cogs.
     * Tannarxi noma'lum tovarlar foydaga kirmaydi. writeOffCost — qaytarilgan, lekin omborga qaytmagan (nuqsonli) tovar tannarxi: cogs ichida qoladi.
     * cashbackEarned yalpi foydadan AYIRILMAYDI, alohida ko'rsatiladi.
     */
    @Transactional(readOnly = true)
    public ProfitSummary profit(long actorId, LocalDate from, LocalDate to) {
        actors.admin(actorId);
        Period p = period(from, to);
        List<ProfitRow> rows = repo.productProfit(p);
        long known = sum(rows, ProfitRow::knownRevenue), cost = sum(rows, ProfitRow::cost), unknown = sum(rows, ProfitRow::unknownCostRevenue);
        long gross = known - cost;
        BigDecimal margin = known > 0
                ? BigDecimal.valueOf(gross).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(known), 2, RoundingMode.HALF_UP)
                : null;
        return new ProfitSummary(p, known + unknown, known, cost, gross, unknown, sum(rows, ProfitRow::writeOffCost),
                repo.cashbackByType(p).getOrDefault("EARN", 0L), margin);
    }

    private static long sum(List<ProfitRow> rows, ToLongFunction<ProfitRow> f) {
        return rows.stream().mapToLong(f).sum();
    }

    static Period period(LocalDate from, LocalDate to) {
        if (from == null || to == null) throw new BadRequestException("Davr boshi va oxirini tanlang");
        if (to.isBefore(from)) throw new BadRequestException("Davr oxiri boshidan oldin bo'lishi mumkin emas");
        if (ChronoUnit.DAYS.between(from, to) > MAX_DAYS) throw new BadRequestException("Davr 3 yildan oshmasin");
        return new Period(from, to, from.atStartOfDay(PosTime.SHOP_ZONE).toInstant(),
                to.plusDays(1).atStartOfDay(PosTime.SHOP_ZONE).toInstant());
    }
}
