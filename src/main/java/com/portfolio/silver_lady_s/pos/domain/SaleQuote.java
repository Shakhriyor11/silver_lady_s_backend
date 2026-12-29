package com.portfolio.silver_lady_s.pos.domain;


import java.util.List;

/**
 * Savat hisobi:
 *  subtotal       — Σ qty × asl narx;
 *  siteDiscount   — Σ sayt chegirmasi;
 *  manualDiscount — kassir chegirmasi;
 *  total          — subtotal − siteDiscount − manualDiscount (mijoz to'laydi).
 */
public record SaleQuote(
        List<QuoteLine> lines,
        ManualDiscount discount,
        Money subtotal,
        Money siteDiscount,
        Money manualDiscount,
        Money total
) {
}
