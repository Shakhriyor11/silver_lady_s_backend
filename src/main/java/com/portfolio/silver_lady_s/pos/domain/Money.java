package com.portfolio.silver_lady_s.pos.domain;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Pul qiymati. Ichkarida butun son tiyinda (so'm × 100) saqlanadi, shuning uchun
 * yaxlitlash xatolari bo'lmaydi; SQLite'da ham INTEGER sifatida yoziladi.
 * Manfiy qiymat ruxsat etiladi (masalan, qaytarish yoki tuzatish summalari).
 */
public final class Money implements Comparable<Money> {

    public static final Money ZERO = new Money(0);

    private static final int SCALE = 2;

    private final long tiyin;

    private Money(long tiyin) {
        this.tiyin = tiyin;
    }

    public static Money ofTiyin(long tiyin) {
        return tiyin == 0 ? ZERO : new Money(tiyin);
    }

    /** 2 xonadan ortiq kasr qismi bo'lsa ArithmeticException — jim yaxlitlanmaydi */
    public static Money of(BigDecimal amount) {
        Objects.requireNonNull(amount, "amount");
        return ofTiyin(amount.movePointRight(SCALE).longValueExact());
    }

    public static Money of(String amount) {
        return of(new BigDecimal(amount));
    }

    public Money plus(Money other) {
        return ofTiyin(Math.addExact(tiyin, other.tiyin));
    }

    public Money minus(Money other) {
        return ofTiyin(Math.subtractExact(tiyin, other.tiyin));
    }

    public Money times(int quantity) {
        return ofTiyin(Math.multiplyExact(tiyin, quantity));
    }

    public Money negate() {
        return ofTiyin(Math.negateExact(tiyin));
    }

    public boolean isZero() {
        return tiyin == 0;
    }

    public boolean isNegative() {
        return tiyin < 0;
    }

    public boolean isPositive() {
        return tiyin > 0;
    }

    public long tiyin() {
        return tiyin;
    }

    public BigDecimal toBigDecimal() {
        return BigDecimal.valueOf(tiyin, SCALE);
    }

    /** Ko'rsatish uchun: "135 000" yoki "135 000.50" (minglar bo'sh joy bilan, manfiy — "-5 000") */
    public String formatted() {
        long abs = Math.abs(tiyin);
        long soms = abs / 100;
        long rest = abs % 100;
        String digits = Long.toString(soms);
        StringBuilder grouped = new StringBuilder();
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && (digits.length() - i) % 3 == 0) grouped.append(' ');
            grouped.append(digits.charAt(i));
        }
        return (tiyin < 0 ? "-" : "") + grouped + (rest == 0 ? "" : String.format(".%02d", rest));
    }

    @Override
    public int compareTo(Money other) {
        return Long.compare(tiyin, other.tiyin);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Money m && m.tiyin == tiyin;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(tiyin);
    }

    @Override
    public String toString() {
        return toBigDecimal().toPlainString();
    }
}
