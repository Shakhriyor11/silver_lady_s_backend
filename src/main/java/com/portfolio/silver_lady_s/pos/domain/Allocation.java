package com.portfolio.silver_lady_s.pos.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Summani qatorlarga og'irligi bo'yicha taqsimlash (largest remainder usuli): har qatorga floor(amount × w / total),
 * qolgan birliklar kasr qismi kattaroq qatorlarga (teng bo'lsa — oldingi qatorga). Natija yig'indisi = amount aniq.
 */
public final class Allocation {

    private Allocation() {
    }

    public static long[] largestRemainder(long amount, long[] weights, long total) {
        long[] result = new long[weights.length];
        if (amount == 0 || total == 0) return result;

        BigDecimal[] remainders = new BigDecimal[weights.length];
        long allocated = 0;
        for (int i = 0; i < weights.length; i++) {
            BigDecimal exact = BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(weights[i]));
            BigDecimal[] qr = exact.divideAndRemainder(BigDecimal.valueOf(total));
            result[i] = qr[0].longValueExact();
            remainders[i] = qr[1];
            allocated += result[i];
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < weights.length; i++) order.add(i);
        order.sort(Comparator.comparing((Integer i) -> remainders[i]).reversed().thenComparing(i -> i));
        for (int k = 0; allocated < amount; k++, allocated++) {
            result[order.get(k)]++;
        }
        return result;
    }
}
