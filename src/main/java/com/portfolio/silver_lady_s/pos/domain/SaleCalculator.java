package com.portfolio.silver_lady_s.pos.domain;

import com.portfolio.silver_lady_s.exception.BadRequestException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Savat summasini hisoblash (sof funksiya, DB'siz). Formulalar:
 *  1. Qator: subtotal = qty × narx; site = qty × (narx − chegirmali narx); net = subtotal − site.
 *  2. Baza = Σ net (sayt chegirmasidan keyingi summa).
 *  3. Kassir chegirmasi: foiz → baza × foiz / 100, tiyingacha HALF_UP; summa → aynan o'zi.
 *     Limit: foizda — foiz ≤ maxFoiz; summada — summa ≤ baza × maxFoiz / 100 (aniq, yaxlitlashsiz).
 *  4. Chegirma qatorlarga net ulushiga proporsional taqsimlanadi (largest remainder usuli):
 *     har qatorga floor(D × net / baza), qolgan tiyinlar kasr qismi kattaroq qatorlarga, teng bo'lsa oldingi qatorga.
 *     Natijada Σ qator chegirmalari = D aniq; bu qaytarish va foyda hisobi uchun kerak.
 */
public final class SaleCalculator {

    private SaleCalculator() {
    }

    public static SaleQuote calculate(List<PricedLine> lines, ManualDiscount discount, int maxDiscountPercent) {
        ManualDiscount d = discount == null ? ManualDiscount.none() : discount;

        long subtotal = 0;
        long site = 0;
        long[] net = new long[lines.size()];
        for (int i = 0; i < lines.size(); i++) {
            PricedLine l = lines.get(i);
            if (l.qty() <= 0) throw new BadRequestException("Miqdor musbat bo'lishi kerak");
            long lineSubtotal = Math.multiplyExact(l.unitPrice().tiyin(), l.qty());
            long lineSite = Math.multiplyExact(l.unitPrice().tiyin() - l.unitSalePrice().tiyin(), l.qty());
            subtotal = Math.addExact(subtotal, lineSubtotal);
            site = Math.addExact(site, lineSite);
            net[i] = lineSubtotal - lineSite;
        }
        long base = subtotal - site;

        long manual = switch (d.type()) {
            case NONE -> 0;
            case PERCENT -> {
                if (d.percent() <= 0 || d.percent() > 100) throw new BadRequestException("Chegirma foizi 1 dan 100 gacha bo'lsin");
                yield BigDecimal.valueOf(base).multiply(BigDecimal.valueOf(d.percent()))
                        .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValueExact();
            }
            case AMOUNT -> {
                if (!d.amount().isPositive()) throw new BadRequestException("Chegirma summasi musbat bo'lsin");
                yield d.amount().tiyin();
            }
        };
        if (manual > base) {
            throw new BadRequestException("Chegirma chek summasidan katta bo'lishi mumkin emas");
        }
        // Foizda — foizning o'zi solishtiriladi (aks holda HALF_UP yaxlitlash ruxsat etilgan foizni ham rad etardi);
        // summada — aniq: manual / base ≤ max / 100  ⇔  manual × 100 ≤ base × max
        boolean overLimit = d.type() == ManualDiscount.Type.PERCENT
                ? d.percent() > maxDiscountPercent
                : Math.multiplyExact(manual, 100) > Math.multiplyExact(base, maxDiscountPercent);
        if (manual > 0 && overLimit) {
            throw new BadRequestException(maxDiscountPercent == 0
                    ? "Sizda chegirma berish huquqi yo'q"
                    : "Chegirma limitingiz: " + maxDiscountPercent + "%");
        }

        long[] allocation = allocate(manual, net, base);
        List<QuoteLine> result = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            PricedLine l = lines.get(i);
            long lineSubtotal = l.unitPrice().tiyin() * l.qty();
            long lineSite = (l.unitPrice().tiyin() - l.unitSalePrice().tiyin()) * l.qty();
            result.add(new QuoteLine(l.variantId(), l.productId(), l.name(), l.sku(), l.sizeLabel(), l.qty(),
                    l.unitPrice(), l.unitSalePrice(),
                    Money.ofTiyin(lineSubtotal), Money.ofTiyin(lineSite), Money.ofTiyin(allocation[i]),
                    Money.ofTiyin(net[i] - allocation[i])));
        }
        return new SaleQuote(List.copyOf(result), d, Money.ofTiyin(subtotal), Money.ofTiyin(site),
                Money.ofTiyin(manual), Money.ofTiyin(base - manual));
    }

    static long[] allocate(long amount, long[] weights, long total) {
        return Allocation.largestRemainder(amount, weights, total);
    }
}
