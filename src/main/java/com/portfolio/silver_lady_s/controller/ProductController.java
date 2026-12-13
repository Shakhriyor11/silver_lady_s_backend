package com.portfolio.silver_lady_s.controller;

import com.portfolio.silver_lady_s.dto.PageResponse;
import com.portfolio.silver_lady_s.dto.product.CategoryDiscountRequest;
import com.portfolio.silver_lady_s.dto.product.CreateProductRequest;
import com.portfolio.silver_lady_s.dto.product.HomeSectionDto;
import com.portfolio.silver_lady_s.dto.product.ProductAdminDto;
import com.portfolio.silver_lady_s.dto.product.ProductDto;
import com.portfolio.silver_lady_s.dto.product.SizeCountDto;
import com.portfolio.silver_lady_s.dto.product.UpdateProductRequest;
import com.portfolio.silver_lady_s.security.UserPrincipal;
import com.portfolio.silver_lady_s.service.ProductService;
import com.portfolio.silver_lady_s.service.ProductViewService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/products")
@RequiredArgsConstructor
@Validated
public class ProductController {

    private final ProductService productService;
    private final ProductViewService productViewService;

    @GetMapping
    public PageResponse<ProductDto> getProducts(
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String sizeFilter,
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @RequestParam(defaultValue = "0")   @Min(0)          int page,
            @RequestParam(defaultValue = "20")  @Min(1) @Max(500) int size,
            Authentication authentication
    ) {
        boolean isAdmin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        Pageable pageable = PageRequest.of(page, size);
        return productService.getProducts(categoryId, search, sort, sizeFilter, includeArchived && isAdmin, pageable);
    }

    @GetMapping("/home-sections")
    public List<HomeSectionDto> getHomeSections(
            @RequestParam(defaultValue = "4") @Min(1) @Max(20) int limit
    ) {
        return productService.getHomeSections(limit);
    }

    @GetMapping("/sizes")
    public List<SizeCountDto> getSizes(@RequestParam(required = false) Long categoryId) {
        return productService.getAvailableSizes(categoryId);
    }

    @GetMapping("/archived")
    @PreAuthorize("hasRole('ADMIN')")
    public PageResponse<ProductDto> getArchived(
            @RequestParam(defaultValue = "0")   @Min(0)          int page,
            @RequestParam(defaultValue = "20")  @Min(1) @Max(500) int size,
            // archived_desc | archived_asc | created_desc | created_asc
            @RequestParam(defaultValue = "archived_desc") String sort
    ) {
        return productService.getArchivedProducts(sort, PageRequest.of(page, size));
    }

    @GetMapping("/{id}")
    public ProductDto getById(@PathVariable Long id, Authentication authentication) {
        boolean isAdmin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        ProductDto dto = isAdmin ? productService.getByIdAny(id) : productService.getById(id);
        if (authentication != null && authentication.getPrincipal() instanceof UserPrincipal up) {
            productViewService.recordView(up.getUserId(), id);
        }
        return dto;
    }

    /** Admin: tannarx bilan. Ommaviy GET /{id} tannarxni hech qachon qaytarmaydi */
    @GetMapping("/{id}/admin")
    @PreAuthorize("hasRole('ADMIN')")
    public ProductAdminDto getAdminById(@PathVariable Long id) {
        return productService.getAdminById(id);
    }

    @GetMapping("/{id}/similar")
    public List<ProductDto> getSimilar(
            @PathVariable Long id,
            @RequestParam(defaultValue = "6") @Min(1) @Max(20) int limit
    ) {
        return productService.getSimilarProducts(id, limit);
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ProductDto> create(@Valid @RequestBody CreateProductRequest req) {
        ProductDto created = productService.create(req);
        return ResponseEntity.created(URI.create("/api/products/" + created.getId())).body(created);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ProductDto update(@PathVariable Long id, @Valid @RequestBody UpdateProductRequest req) {
        return productService.update(id, req);
    }

    @PatchMapping("/{id}/archive")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> archive(@PathVariable Long id) {
        productService.archive(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/permanent")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> permanentDelete(@PathVariable Long id) {
        productService.permanentDelete(id);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/restore")
    @PreAuthorize("hasRole('ADMIN')")
    public ProductDto restore(@PathVariable Long id) {
        return productService.restore(id);
    }

    @PatchMapping("/category/{categoryId}/discount")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Integer>> applyCategoryDiscount(
            @PathVariable Long categoryId,
            @Valid @RequestBody CategoryDiscountRequest req) {
        int updated = productService.applyCategoryDiscount(categoryId, req.getDiscountPercent(), req.getDiscountAmount(),
                req.getDiscountStartsAt(), req.getDiscountEndsAt());
        return ResponseEntity.ok(Map.of("updated", updated));
    }
}
