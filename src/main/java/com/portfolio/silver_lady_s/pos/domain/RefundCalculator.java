package com.portfolio.silver_lady_s.pos.domain;


import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Qaytarish hisob-kitobi (sof funksiyalar).
 *
 * Qatordan ulush ("jamg'arma" usuli): k dona uchun ulush = floor(qiymat × k / sotilgan_soni).
 * Bu safargi ulush = ulush(oldin + hozir) − ulush(oldin). Shunda bir nechta qisman qaytarishning
 * yig'indisi oxirida aynan qator qiymatiga teng bo'ladi (yaxlitlashdan tiyin yo'qolmaydi va ortmaydi).
 *
 * Pulni to'lov turlariga taqsimlash ham jamg'arma usulida: jami qaytarilgan pul (oldingi + hozir)
 * asl to'lovlar ulushiga taqsimlanadi, bu safargisi = farq. Har bir tur asl to'lovidan oshmaydi.
 */
public final class RefundCalculator {

    private RefundCalculator() {
    }

    public static long share(long value, int alreadyReturned, int returningNow, int soldQty) {
        return cumulative(value, alreadyReturned + returningNow, soldQty) - cumulative(value, alreadyReturned, soldQty);
    }

    private static long cumulative(long value, int qty, int soldQty) {
        return BigDecimal.valueOf(value).multiply(BigDecimal.valueOf(qty))
                .divide(BigDecimal.valueOf(soldQty), 0, RoundingMode.FLOOR).longValueExact();
    }

    /**
     * @param paid           asl pul to'lovlari (turi → summa)
     * @param previouslyRefunded oldingi qaytarishlarda shu turlar bo'yicha qaytarilgan
     * @param refundNow      hozir qaytariladigan pul
     */
    public static Map<PaymentMethod, Money> splitByPayments(Map<PaymentMethod, Money> paid,
                                                            Map<PaymentMethod, Money> previouslyRefunded,
                                                            Money refundNow) {
        Map<PaymentMethod, Money> result = new EnumMap<>(PaymentMethod.class);
        if (!refundNow.isPositive()) return result;

        List<PaymentMethod> methods = new ArrayList<>(paid.keySet());
        long[] weights = methods.stream().mapToLong(m -> paid.get(m).tiyin()).toArray();
        long totalPaid = 0;
        for (long w : weights) totalPaid += w;
        long previousTotal = previouslyRefunded.values().stream().mapToLong(Money::tiyin).sum();
        if (previousTotal + refundNow.tiyin() > totalPaid) {
            throw new IllegalStateException("Qaytariladigan pul to'langan puldan oshib ketdi");
        }

        long[] cumulative = Allocation.largestRemainder(previousTotal + refundNow.tiyin(), weights, totalPaid);
        long[] now = new long[methods.size()];
        long deficit = 0;
        for (int i = 0; i < methods.size(); i++) {
            long prev = previouslyRefunded.getOrDefault(methods.get(i), Money.ZERO).tiyin();
            now[i] = cumulative[i] - prev;
            if (now[i] < 0) {           // qoldiq tiyinlar boshqa turga o'tib ketgan holat
                deficit += -now[i];
                now[i] = 0;
            }
        }
        // Manfiy chiqqan tiyinlarni eng katta qaytarishli turlardan ayiramiz (yig'indi refundNow ga teng qoladi)
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < methods.size(); i++) order.add(i);
        order.sort(Comparator.comparingLong((Integer i) -> now[i]).reversed());
        for (int i : order) {
            if (deficit == 0) break;
            long take = Math.min(deficit, now[i]);
            now[i] -= take;
            deficit -= take;
        }
        for (int i = 0; i < methods.size(); i++) {
            if (now[i] > 0) result.put(methods.get(i), Money.ofTiyin(now[i]));
        }
        return result;
    }
}
