package com.portfolio.silver_lady_s.dto.product;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.portfolio.silver_lady_s.entity.Product;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;

/**
 * Admin uchun mahsulot: ProductDto maydonlari + tannarx.
 * Tannarx ataylab ProductDto'ga qo'shilmagan — ommaviy endpointlar unga tasodifan chiqarib yubormasligi uchun.
 * JSON shakli ProductDto bilan bir xil, faqat qo'shimcha "costPrice" maydoni bor.
 */
@Getter
@AllArgsConstructor
public class ProductAdminDto {

    @JsonUnwrapped
    private ProductDto product;

    private BigDecimal costPrice;

    public static ProductAdminDto from(Product p) {
        return new ProductAdminDto(ProductDto.from(p), p.getCostPrice());
    }
}
