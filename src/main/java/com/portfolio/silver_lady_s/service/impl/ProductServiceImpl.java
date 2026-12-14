package com.portfolio.silver_lady_s.service.impl;

import com.portfolio.silver_lady_s.config.CacheConfig;
import com.portfolio.silver_lady_s.dto.PageResponse;
import com.portfolio.silver_lady_s.dto.category.CategoryDto;
import com.portfolio.silver_lady_s.dto.product.CreateProductRequest;
import com.portfolio.silver_lady_s.dto.product.HomeSectionDto;
import com.portfolio.silver_lady_s.dto.product.ProductAdminDto;
import com.portfolio.silver_lady_s.dto.product.ProductDto;
import com.portfolio.silver_lady_s.dto.product.SizeCountDto;
import com.portfolio.silver_lady_s.dto.product.SizeEntryRequest;
import com.portfolio.silver_lady_s.dto.product.UpdateProductRequest;
import com.portfolio.silver_lady_s.entity.Category;
import com.portfolio.silver_lady_s.entity.Product;
import com.portfolio.silver_lady_s.entity.ProductSizeEntry;
import com.portfolio.silver_lady_s.exception.BadRequestException;
import com.portfolio.silver_lady_s.exception.ConflictException;
import com.portfolio.silver_lady_s.exception.NotFoundException;
import com.portfolio.silver_lady_s.repository.CategoryRepository;
import com.portfolio.silver_lady_s.repository.ProductRepository;
import com.portfolio.silver_lady_s.service.ProductService;
import com.portfolio.silver_lady_s.util.SlugUtil;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class ProductServiceImpl implements ProductService {

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;

    @PersistenceContext
    private EntityManager em;

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ProductDto> getProducts(Long categoryId, String search, String sort,
                                                String sizeFilter, boolean includeArchived, Pageable pageable) {
        String q    = StringUtils.hasText(search)     ? search.trim()     : null;
        String size = StringUtils.hasText(sizeFilter) ? sizeFilter.trim() : null;

        Page<Long> idPage = (q == null && categoryId == null && size == null)
                ? (includeArchived
                    ? ("price_asc".equals(sort)  ? productRepository.findIdsByOrderByPriceAsc(pageable)
                     : "price_desc".equals(sort) ? productRepository.findIdsByOrderByPriceDesc(pageable)
                     :                             productRepository.findIdsByOrderByIdDesc(pageable))
                    : ("price_asc".equals(sort)  ? productRepository.findIdsByActiveTrueOrderByPriceAsc(pageable)
                     : "price_desc".equals(sort) ? productRepository.findIdsByActiveTrueOrderByPriceDesc(pageable)
                     :                             productRepository.findIdsByActiveTrueOrderByIdDesc(pageable)))
                : productRepository.findActiveIds(q, categoryId, size, sort, includeArchived, pageable);

        return fetchByIds(idPage, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SizeCountDto> getAvailableSizes(Long categoryId) {
        List<Object[]> rows = categoryId != null
                ? productRepository.findSizesWithCountsByCategory(categoryId)
                : productRepository.findSizesWithCounts();
        return rows.stream()
                .map(row -> new SizeCountDto((String) row[0], ((Number) row[1]).longValue()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(CacheConfig.CACHE_HOME_SECTIONS)
    public List<HomeSectionDto> getHomeSections(int limitPerCategory) {
        List<Category> flattened = categoryRepository.findAllByParentIsNullOrderBySortOrderAscIdAsc().stream()
                .flatMap(c -> Stream.concat(Stream.of(c), c.getChildren().stream()))
                .toList();
        if (flattened.isEmpty()) return List.of();

        List<Long> categoryIds = flattened.stream().map(Category::getId).toList();
        List<Object[]> rows = productRepository.findTopProductIdsByCategoryIds(categoryIds, limitPerCategory);
        if (rows.isEmpty()) return List.of();

        Map<Long, List<Long>> productIdsByCategory = new LinkedHashMap<>();
        for (Object[] row : rows) {
            Long categoryId = ((Number) row[0]).longValue();
            Long productId = ((Number) row[1]).longValue();
            productIdsByCategory.computeIfAbsent(categoryId, k -> new ArrayList<>()).add(productId);
        }

        List<Long> allProductIds = rows.stream().map(row -> ((Number) row[1]).longValue()).distinct().toList();
        Map<Long, Product> productsById = productRepository.findByIdsWithDetails(allProductIds).stream()
                .collect(Collectors.toMap(Product::getId, p -> p));

        List<HomeSectionDto> sections = new ArrayList<>();
        for (Category cat : flattened) {
            List<Long> ids = productIdsByCategory.get(cat.getId());
            if (ids == null || ids.isEmpty()) continue;
            List<ProductDto> products = ids.stream()
                    .map(productsById::get)
                    .filter(Objects::nonNull)
                    .map(ProductDto::from)
                    .toList();
            if (!products.isEmpty()) {
                sections.add(new HomeSectionDto(CategoryDto.from(cat), products));
            }
        }
        return sections;
    }

    private PageResponse<ProductDto> fetchByIds(Page<Long> idPage, Pageable pageable) {
        List<Long> ids = idPage.getContent();
        if (ids.isEmpty()) return new PageResponse<>(new PageImpl<>(List.of(), pageable, 0));
        Map<Long, Product> byId = productRepository.findByIdsWithDetails(ids).stream()
                .collect(Collectors.toMap(Product::getId, p -> p));
        List<ProductDto> dtos = ids.stream()
                .map(byId::get).filter(Objects::nonNull).map(ProductDto::from).toList();
        return new PageResponse<>(new PageImpl<>(dtos, pageable, idPage.getTotalElements()));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ProductDto> getArchivedProducts(String sort, Pageable pageable) {
        Page<Long> ids = switch (sort == null ? "" : sort) {
            case "archived_asc" -> productRepository.findArchivedIdsOrderByArchivedAtAsc(pageable);
            case "created_desc" -> productRepository.findArchivedIdsOrderByCreatedAtDesc(pageable);
            case "created_asc"  -> productRepository.findArchivedIdsOrderByCreatedAtAsc(pageable);
            default             -> productRepository.findArchivedIdsOrderByArchivedAtDesc(pageable);
        };
        return fetchByIds(ids, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public ProductDto getById(Long id) {
        return ProductDto.from(productRepository.findByIdAndActiveTrueWithImages(id)
                .orElseThrow(() -> new NotFoundException("Product not found: id=" + id)));
    }

    @Override
    @Transactional(readOnly = true)
    public ProductDto getByIdAny(Long id) {
        return ProductDto.from(productRepository.findByIdWithImages(id)
                .orElseThrow(() -> new NotFoundException("Product not found: id=" + id)));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProductDto> getSimilarProducts(Long productId, int limit) {
        Product product = productRepository.findWithCategoryById(productId)
                .orElseThrow(() -> new NotFoundException("Product not found: id=" + productId));

        List<Long> categoryIds = product.getCategories().stream()
                .map(Category::getId)
                .toList();

        if (categoryIds.isEmpty()) return List.of();

        return productRepository
                .findSimilar(categoryIds, productId, PageRequest.of(0, limit))
                .stream()
                .map(ProductDto::from)
                .toList();
    }

    @Override
    @Transactional
    public ProductDto create(CreateProductRequest req) {
        List<Category> cats = resolveCategories(req.getCategoryIds());

        Product p = new Product();
        p.setName(req.getName().trim());
        p.setNameUz(req.getNameUz());
        p.setNameRu(req.getNameRu());
        p.setNameEn(req.getNameEn());
        p.setDescription(req.getDescription());
        p.setDescriptionUz(req.getDescriptionUz());
        p.setDescriptionRu(req.getDescriptionRu());
        p.setDescriptionEn(req.getDescriptionEn());
        p.setPrice(req.getPrice());
        applyCostAndSku(p, req.getCostPrice(), req.getSku());
        p.setDiscountPercent(req.getDiscountPercent());
        p.setDiscountAmount(req.getDiscountAmount());
        p.setDiscountStartsAt(req.getDiscountStartsAt());
        p.setDiscountEndsAt(req.getDiscountEndsAt());
        p.getCategories().addAll(cats);
        if (req.getActive() != null) applyActive(p, req.getActive());
        p.setSeoTitle(req.getSeoTitle());
        p.setSeoDescription(req.getSeoDescription());

        if (req.getSizeEntries() != null && !req.getSizeEntries().isEmpty()) {
            for (int i = 0; i < req.getSizeEntries().size(); i++) {
                SizeEntryRequest ser = req.getSizeEntries().get(i);
                ProductSizeEntry entry = new ProductSizeEntry();
                entry.setProduct(p);
                entry.setSize(ser.size());
                entry.setQuantity(ser.quantity());
                entry.setSortOrder(i);
                p.getSizeEntries().add(entry);
            }
            p.setStockQuantity(req.getSizeEntries().stream().mapToInt(SizeEntryRequest::quantity).sum());
        } else {
            p.setStockQuantity(req.getStockQuantity() != null ? req.getStockQuantity() : 0);
        }

        Product saved = productRepository.save(p);
        saved.setSlug(SlugUtil.slugifyWithId(saved.getName(), saved.getId()));
        return ProductDto.from(saved);
    }

    @Override
    @Transactional
    public ProductDto update(Long id, UpdateProductRequest req) {
        Product p = productRepository.findWithCategoryById(id)
                .orElseThrow(() -> new NotFoundException("Product not found: id=" + id));

        List<Category> cats = resolveCategories(req.getCategoryIds());

        p.setName(req.getName().trim());
        p.setNameUz(req.getNameUz());
        p.setNameRu(req.getNameRu());
        p.setNameEn(req.getNameEn());
        p.setDescription(req.getDescription());
        p.setDescriptionUz(req.getDescriptionUz());
        p.setDescriptionRu(req.getDescriptionRu());
        p.setDescriptionEn(req.getDescriptionEn());
        p.setPrice(req.getPrice());
        applyCostAndSku(p, req.getCostPrice(), req.getSku());
        p.setDiscountPercent(req.getDiscountPercent());
        p.setDiscountAmount(req.getDiscountAmount());
        p.setDiscountStartsAt(req.getDiscountStartsAt());
        p.setDiscountEndsAt(req.getDiscountEndsAt());
        p.getCategories().clear();
        p.getCategories().addAll(cats);
        if (req.getActive() != null) applyActive(p, req.getActive());
        p.setSeoTitle(req.getSeoTitle());
        p.setSeoDescription(req.getSeoDescription());
        if (p.getSlug() == null) {
            p.setSlug(SlugUtil.slugifyWithId(p.getName(), p.getId()));
        }

        if (req.getSizeEntries() != null) {
            mergeSizeEntries(p, req.getSizeEntries());
            p.setStockQuantity(req.getSizeEntries().stream().mapToInt(SizeEntryRequest::quantity).sum());
        } else if (req.getStockQuantity() != null) {
            p.setStockQuantity(req.getStockQuantity());
        }

        return ProductDto.from(productRepository.save(p));
    }

    /**
     * Tannarx va artikul: null — o'zgarmaydi (eski admin forma ularni yubormaydi, o'chirib yubormasligi kerak);
     * artikul bo'sh qator bo'lsa o'chiriladi. Artikul boshqa mahsulotda bo'lsa — 409.
     */
    private void applyCostAndSku(Product p, BigDecimal costPrice, String sku) {
        if (costPrice != null) p.setCostPrice(costPrice);
        if (sku == null) return;
        String clean = sku.trim();
        if (clean.isEmpty()) {
            p.setSku(null);
            return;
        }
        boolean taken = p.getId() == null
                ? productRepository.existsBySku(clean)
                : productRepository.existsBySkuAndIdNot(clean, p.getId());
        if (taken) throw new ConflictException("SKU already in use: " + clean);
        p.setSku(clean);
    }

    /** Admin: mahsulot tannarx bilan (arxivlanganlar ham) */
    @Override
    @Transactional(readOnly = true)
    public ProductAdminDto getAdminById(Long id) {
        return ProductAdminDto.from(productRepository.findByIdWithImages(id)
                .orElseThrow(() -> new NotFoundException("Product not found: id=" + id)));
    }

    /** active holatini o'zgartiradi va arxivga tushgan vaqtni (archivedAt) yuritadi */
    private void applyActive(Product p, boolean active) {
        if (!active && (p.isActive() || p.getArchivedAt() == null)) {
            p.setArchivedAt(Instant.now());
        } else if (active) {
            p.setArchivedAt(null);
        }
        p.setActive(active);
    }

    private void mergeSizeEntries(Product p, List<SizeEntryRequest> requested) {
        Map<String, ProductSizeEntry> currentBySize =
                p.getSizeEntries().stream()
                        .collect(Collectors.toMap(
                                ProductSizeEntry::getSize, e -> e));

        Set<String> requestedSizes = requested.stream()
                .map(SizeEntryRequest::size)
                .collect(Collectors.toSet());

        p.getSizeEntries().removeIf(e -> !requestedSizes.contains(e.getSize()));

        for (int i = 0; i < requested.size(); i++) {
            SizeEntryRequest ser = requested.get(i);
            if (currentBySize.containsKey(ser.size())) {
                ProductSizeEntry existing = currentBySize.get(ser.size());
                existing.setQuantity(ser.quantity());
                existing.setSortOrder(i);
            } else {
                ProductSizeEntry entry = new ProductSizeEntry();
                entry.setProduct(p);
                entry.setSize(ser.size());
                entry.setQuantity(ser.quantity());
                entry.setSortOrder(i);
                p.getSizeEntries().add(entry);
            }
        }
    }

    @Override
    @Transactional
    public void archive(Long id) {
        Product p = productRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Product not found: id=" + id));
        applyActive(p, false);
        productRepository.save(p);
        em.createNativeQuery("DELETE FROM cart_items WHERE product_id = :id")
                .setParameter("id", id).executeUpdate();
    }

    @Override
    @Transactional
    public void permanentDelete(Long id) {
        if (!productRepository.existsById(id))
            throw new NotFoundException("Product not found: id=" + id);
        em.createNativeQuery("UPDATE order_items      SET product_id = NULL WHERE product_id = :id").setParameter("id", id).executeUpdate();
        em.createNativeQuery("UPDATE contact_messages SET product_id = NULL WHERE product_id = :id").setParameter("id", id).executeUpdate();
        em.createNativeQuery("DELETE FROM product_views WHERE product_id = :id").setParameter("id", id).executeUpdate();
        em.createNativeQuery("DELETE FROM cart_items   WHERE product_id = :id").setParameter("id", id).executeUpdate();
        productRepository.deleteById(id);
    }

    @Override
    @Transactional
    public ProductDto restore(Long id) {
        Product p = productRepository.findByIdAndActiveFalse(id)
                .orElseThrow(() -> new NotFoundException("Inactive product not found: id=" + id));
        applyActive(p, true);
        return ProductDto.from(productRepository.save(p));
    }

    @Override
    @Transactional
    public int applyCategoryDiscount(Long categoryId, Integer discountPercent, BigDecimal discountAmount,
                                      Instant discountStartsAt, Instant discountEndsAt) {
        if (discountPercent != null && discountAmount != null) {
            throw new BadRequestException("Faqat foiz yoki summadan bittasini tanlang");
        }
        if (!categoryRepository.existsById(categoryId)) {
            throw new NotFoundException("Category not found: id=" + categoryId);
        }
        List<Product> products = productRepository.findAllByCategoriesId(categoryId);
        for (Product p : products) {
            p.setDiscountPercent(discountPercent);
            p.setDiscountAmount(discountAmount);
            p.setDiscountStartsAt(discountStartsAt);
            p.setDiscountEndsAt(discountEndsAt);
        }
        productRepository.saveAll(products);
        return products.size();
    }

    // ─────────────────────────────────────────────────────────────────────────

    private List<Category> resolveCategories(List<Long> ids) {
        List<Category> cats = categoryRepository.findAllById(ids);
        if (cats.size() != ids.size()) {
            Set<Long> foundSet = cats.stream().map(Category::getId).collect(Collectors.toSet());
            List<Long> missing = ids.stream().filter(id -> !foundSet.contains(id)).toList();
            throw new NotFoundException("Categories not found: " + missing);
        }
        return cats;
    }
}
