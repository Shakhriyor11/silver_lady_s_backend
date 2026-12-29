package com.portfolio.silver_lady_s.pos.domain;


/** Hisoblangan savat qatori. Tannarx yo'q — bu obyekt kassir ekraniga chiqadi. */
public record QuoteLine(
        long variantId,
        long productId,
        String name,
        String sku,
        String sizeLabel,
        int qty,
        Money unitPrice,
        Money unitSalePrice,
        Money lineSubtotal,
        Money lineSiteDiscount,
        Money lineManualDiscount,
        Money lineTotal
) {
    public Money unitSiteDiscount() {
        return unitPrice.minus(unitSalePrice);
    }
}
