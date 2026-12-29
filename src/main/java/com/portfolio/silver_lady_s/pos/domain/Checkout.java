package com.portfolio.silver_lady_s.pos.domain;


import java.math.BigDecimal;

/**
 * Savat + cashback hisobi (ekran va yakunlash uchun).
 *  sale.total()      — chek summasi (savdo summasi);
 *  cashbackSpent     — cashback bilan to'lanadigan qism;
 *  amountDue         — haqiqiy pul bilan to'lanadigan = total − cashbackSpent (to'lovlar yig'indisi shunga teng bo'lishi shart);
 *  cashbackEarned    — shu sotuvdan beriladigan cashback (amountDue dan hisoblanadi);
 *  maxSpendable      — hozir sarflash mumkin bo'lgan eng katta summa (qoida va balans bo'yicha).
 */
public record Checkout(
        SaleQuote sale,
        Money cashbackSpent,
        Money amountDue,
        Money cashbackEarned,
        BigDecimal cashbackPercent,
        Money customerBalance,
        Money maxSpendable
) {
}
