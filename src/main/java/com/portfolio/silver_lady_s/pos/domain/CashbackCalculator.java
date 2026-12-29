package com.portfolio.silver_lady_s.pos.domain;


import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Cashback formulalari (hujjatlashtirilgan, yashirin taxminsiz):
 *  - Berish bazasi = chek summasi − cashback bilan to'langan qism (cashback bilan to'langanga yangi cashback berilmaydi).
 *  - Berilgan cashback = baza × foiz / 100, PASTGA butun so'mgacha (mijoz foydasiga emas, do'kon foydasiga yaxlitlanadi).
 *  - Sarflash chegarasi = chek summasi × maxFoiz / 100, pastga tiyingacha; va mijoz balansidan oshmaydi.
 */
public final class CashbackCalculator {

    private static final long TIYIN_PER_SOM = 100;

    private CashbackCalculator() {
    }

    public static Money earned(Money base, BigDecimal percent) {
        if (percent == null || percent.signum() <= 0 || !base.isPositive()) return Money.ZERO;
        BigDecimal soms = BigDecimal.valueOf(base.tiyin()).multiply(percent)
                .divide(BigDecimal.valueOf(100L * TIYIN_PER_SOM), 0, RoundingMode.FLOOR);
        return Money.ofTiyin(soms.longValueExact() * TIYIN_PER_SOM);
    }

    public static Money maxSpendByRule(Money total, int maxSpendPercent) {
        if (maxSpendPercent <= 0 || !total.isPositive()) return Money.ZERO;
        return Money.ofTiyin(BigDecimal.valueOf(total.tiyin()).multiply(BigDecimal.valueOf(maxSpendPercent))
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.FLOOR).longValueExact());
    }
}
