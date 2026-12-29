package com.portfolio.silver_lady_s.dto.pos;

import com.portfolio.silver_lady_s.entity.Category;
import com.portfolio.silver_lady_s.entity.Product;
import com.portfolio.silver_lady_s.entity.ProductImage;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * Kassa katalogi uchun mahsulot. Chegirma maydonlari xom holda yuboriladi — kassa chegirmali narxni
 * sotuv paytida o'zi hisoblaydi (offline'da ham chegirma muddati boshlanishi/tugashi mumkin).
 * Nomlar (mahsulot va kategoriya) o'zbekcha: nameUz, bo'sh bo'lsa name.
 * Tannarx shu yerda bor, shuning uchun bu DTO faqat POS rolli endpointda qaytariladi.
 */
public record PosCatalogItemDto(
        Long id,
        String name,
        String sku,
        boolean active,
        BigDecimal price,
        BigDecimal costPrice,
        Integer discountPercent,
        BigDecimal discountAmount,
        Instant discountStartsAt,
        Instant discountEndsAt,
        int stockQuantity,
        List<Size> sizes,
        List<String> categories,
        List<Long> categoryIds,
        String imageUrl,
        Instant updatedAt
) {
    /** Kassir uchun nusxa: tannarx yo'q (null maydon JSON'ga chiqmaydi) */
    public PosCatalogItemDto withoutCost() {
        return new PosCatalogItemDto(id, name, sku, active, price, null, discountPercent, discountAmount, discountStartsAt,
                discountEndsAt, stockQuantity, sizes, categories, categoryIds, imageUrl, updatedAt);
    }

    public record Size(Long id, String size, int quantity) {
    }

    /** Saytda ko'rinadigan o'zbekcha nom; to'ldirilmagan bo'lsa — asosiy nom (saytdagi t(obj, "name") qoidasi) */
    public static String uzOrDefault(String uz, String fallback) {
        return uz != null && !uz.isBlank() ? uz : fallback;
    }

    public static PosCatalogItemDto from(Product p) {
        String imageUrl = p.getImages().stream()
                .sorted(Comparator.comparing(ProductImage::isPrimary).reversed())
                .map(ProductImage::getUrl)
                .findFirst()
                .orElse(null);
        return new PosCatalogItemDto(
                p.getId(),
                uzOrDefault(p.getNameUz(), p.getName()),
                p.getSku(),
                p.isActive(),
                p.getPrice(),
                p.getCostPrice(),
                p.getDiscountPercent(),
                p.getDiscountAmount(),
                p.getDiscountStartsAt(),
                p.getDiscountEndsAt(),
                p.getStockQuantity(),
                p.getSizeEntries().stream().map(e -> new Size(e.getId(), e.getSize(), e.getQuantity())).toList(),
                p.getCategories().stream().sorted(Comparator.comparing(Category::getId)).map(c -> uzOrDefault(c.getNameUz(), c.getName())).toList(),
                p.getCategories().stream().map(Category::getId).sorted().toList(),
                imageUrl,
                p.getUpdatedAt());
    }
}
