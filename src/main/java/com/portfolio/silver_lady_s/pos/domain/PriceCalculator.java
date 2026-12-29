package com.portfolio.silver_lady_s.pos.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

/**
 * Saytdagi chegirmali narx. Formula backend'dagi ProductDto.computeSalePrice bilan aynan bir xil bo'lishi shart
 * (sayt va kassada narx farq qilmasligi uchun):
 *  - chegirma oynasi: starts == null yoki now >= starts, va ends == null yoki now < ends;
 *  - foiz > 0 bo'lsa: price × (1 − foiz/100), 2 xonagacha HALF_UP;
 *  - aks holda summa > 0 bo'lsa: price − summa, manfiy bo'lsa 0;
 *  - foiz summadan ustun.
 */
public final class PriceCalculator {

    private PriceCalculator() {
    }

    public static Money salePrice(Money price, Integer discountPercent, Money discountAmount,
                                  Instant startsAt, Instant endsAt, Instant now) {
        boolean inWindow = (startsAt == null || !now.isBefore(startsAt))
                && (endsAt == null || now.isBefore(endsAt));
        if (!inWindow) return price;

        if (discountPercent != null && discountPercent > 0) {
            BigDecimal factor = BigDecimal.ONE.subtract(
                    BigDecimal.valueOf(discountPercent).divide(BigDecimal.valueOf(100)));
            return Money.of(price.toBigDecimal().multiply(factor).setScale(2, RoundingMode.HALF_UP));
        }
        if (discountAmount != null && discountAmount.isPositive()) {
            Money result = price.minus(discountAmount);
            return result.isNegative() ? Money.ZERO : result;
        }
        return price;
    }
}
