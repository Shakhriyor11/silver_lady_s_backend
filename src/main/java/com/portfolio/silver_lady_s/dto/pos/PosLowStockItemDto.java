package com.portfolio.silver_lady_s.dto.pos;

/** Kam qolgan mahsulot yoki o'lcham (sizeEntryId/size o'lchamsiz mahsulotlarda null) */
public record PosLowStockItemDto(
        Long productId,
        String name,
        String sku,
        Long sizeEntryId,
        String size,
        int quantity
) {
}
