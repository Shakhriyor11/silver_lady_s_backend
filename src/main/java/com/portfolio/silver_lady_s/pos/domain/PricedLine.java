package com.portfolio.silver_lady_s.pos.domain;


/** Hisob-kitobga kiruvchi qator: narxlar bazadan (saytdan) olingan, kassir kiritmagan. */
public record PricedLine(
        long variantId,
        long productId,
        String name,
        String sku,
        String sizeLabel,
        int qty,
        Money unitPrice,
        Money unitSalePrice
) {
}
