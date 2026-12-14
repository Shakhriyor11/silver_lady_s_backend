package com.portfolio.silver_lady_s.service.impl;

import com.portfolio.silver_lady_s.dto.PageResponse;
import com.portfolio.silver_lady_s.dto.product.CreateProductRequest;
import com.portfolio.silver_lady_s.dto.product.ProductDto;
import com.portfolio.silver_lady_s.dto.product.UpdateProductRequest;
import com.portfolio.silver_lady_s.entity.Category;
import com.portfolio.silver_lady_s.entity.Product;
import com.portfolio.silver_lady_s.exception.NotFoundException;
import com.portfolio.silver_lady_s.repository.CategoryRepository;
import com.portfolio.silver_lady_s.repository.ProductRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceImplTest {

    @Mock private ProductRepository productRepository;
    @Mock private CategoryRepository categoryRepository;
    @Mock private EntityManager em;
    @Mock private Query nativeQuery;

    @InjectMocks private ProductServiceImpl productService;

    private Category category;
    private Product product;

    @BeforeEach
    void setUp() {
        category = new Category();
        category.setId(1L);
        category.setName("Uzuklar");

        product = new Product();
        product.setId(10L);
        product.setName("Oltin uzuk");
        product.setDescription("24 karat oltin");
        product.setPrice(new BigDecimal("500000.00"));
        product.getCategories().add(category);
        product.setActive(true);
    }

    // ── getById ──────────────────────────────────────────────────────────────────

    @Test
    void getById_activeProduct_returnsDto() {
        when(productRepository.findByIdAndActiveTrueWithImages(10L)).thenReturn(Optional.of(product));

        ProductDto result = productService.getById(10L);

        assertThat(result.getId()).isEqualTo(10L);
        assertThat(result.getName()).isEqualTo("Oltin uzuk");
        assertThat(result.getPrice()).isEqualByComparingTo("500000.00");
        assertThat(result.getCategories()).hasSize(1);
        assertThat(result.getCategories().get(0).getId()).isEqualTo(1L);
        assertThat(result.isActive()).isTrue();
    }

    @Test
    void getById_notFound_throwsNotFoundException() {
        when(productRepository.findByIdAndActiveTrueWithImages(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.getById(99L))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("99");
    }

    // ── create ───────────────────────────────────────────────────────────────────

    @Test
    void create_success_returnsDto() {
        CreateProductRequest req = new CreateProductRequest();
        req.setName("  Kumush uzuk  ");
        req.setDescription("Sterling kumush");
        req.setPrice(new BigDecimal("120000.00"));
        req.setCategoryIds(List.of(1L));

        when(categoryRepository.findAllById(List.of(1L))).thenReturn(List.of(category));
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> {
            Product p = inv.getArgument(0);
            p.setId(11L);
            return p;
        });

        ProductDto result = productService.create(req);

        assertThat(result.getName()).isEqualTo("Kumush uzuk");
        assertThat(result.getId()).isEqualTo(11L);
    }

    @Test
    void create_categoryNotFound_throwsNotFoundException() {
        CreateProductRequest req = new CreateProductRequest();
        req.setName("Uzuk");
        req.setPrice(new BigDecimal("100000.00"));
        req.setCategoryIds(List.of(99L));

        when(categoryRepository.findAllById(List.of(99L))).thenReturn(List.of());

        assertThatThrownBy(() -> productService.create(req))
                .isInstanceOf(NotFoundException.class);
    }

    // ── update ───────────────────────────────────────────────────────────────────

    @Test
    void update_success() {
        UpdateProductRequest req = new UpdateProductRequest();
        req.setName("Yangilangan uzuk");
        req.setPrice(new BigDecimal("600000.00"));
        req.setCategoryIds(List.of(1L));

        when(productRepository.findWithCategoryById(10L)).thenReturn(Optional.of(product));
        when(categoryRepository.findAllById(List.of(1L))).thenReturn(List.of(category));
        when(productRepository.save(product)).thenReturn(product);

        ProductDto result = productService.update(10L, req);

        assertThat(result.getName()).isEqualTo("Yangilangan uzuk");
        assertThat(result.getPrice()).isEqualByComparingTo("600000.00");
    }

    @Test
    void update_productNotFound_throwsNotFoundException() {
        UpdateProductRequest req = new UpdateProductRequest();
        req.setName("X");
        req.setPrice(BigDecimal.ONE);
        req.setCategoryIds(List.of(1L));

        when(productRepository.findWithCategoryById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.update(99L, req))
                .isInstanceOf(NotFoundException.class);
    }

    // ── archive (soft delete) ─────────────────────────────────────────────────────

    @Test
    void archive_setsActiveFalse() {
        when(productRepository.findById(10L)).thenReturn(Optional.of(product));
        when(productRepository.save(product)).thenReturn(product);
        when(em.createNativeQuery(anyString())).thenReturn(nativeQuery);
        when(nativeQuery.setParameter(anyString(), any())).thenReturn(nativeQuery);

        // @InjectMocks konstruktor orqali yaratadi, shuning uchun @PersistenceContext maydoni alohida beriladi
        ReflectionTestUtils.setField(productService, "em", em);

        productService.archive(10L);

        assertThat(product.isActive()).isFalse();
        verify(productRepository).save(product);
    }

    @Test
    void archive_notFound_throwsNotFoundException() {
        when(productRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.archive(99L))
                .isInstanceOf(NotFoundException.class);
    }

    // ── restore ──────────────────────────────────────────────────────────────────

    @Test
    void restore_inactiveProduct_setsActiveTrue() {
        product.setActive(false);
        when(productRepository.findByIdAndActiveFalse(10L)).thenReturn(Optional.of(product));
        when(productRepository.save(product)).thenReturn(product);

        ProductDto result = productService.restore(10L);

        assertThat(product.isActive()).isTrue();
        assertThat(result.isActive()).isTrue();
    }

    @Test
    void restore_activeProduct_throwsNotFoundException() {
        when(productRepository.findByIdAndActiveFalse(10L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.restore(10L))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("Inactive product");
    }

    // ── getSimilarProducts ────────────────────────────────────────────────────────

    @Test
    void getSimilarProducts_productNotFound_throwsNotFoundException() {
        when(productRepository.findWithCategoryById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.getSimilarProducts(99L, 5))
                .isInstanceOf(NotFoundException.class);
    }

    // ── getProducts (full-text search) ────────────────────────────────────────────

    @Test
    void getProducts_withSearchQuery_callsFindActiveIds() {
        var pageable = PageRequest.of(0, 20);
        when(productRepository.findActiveIds("uzuk", null, null, null, false, pageable))
                .thenReturn(new PageImpl<>(List.of(10L)));
        when(productRepository.findByIdsWithDetails(List.of(10L)))
                .thenReturn(List.of(product));

        PageResponse<ProductDto> result = productService.getProducts(null, "uzuk", null, null, false, pageable);

        assertThat(result.getContent()).hasSize(1);
        verify(productRepository).findActiveIds("uzuk", null, null, null, false, pageable);
        verify(productRepository).findByIdsWithDetails(List.of(10L));
        verify(productRepository, never()).findIdsByActiveTrueOrderByIdDesc(any());
    }

    @Test
    void getProducts_withSearchAndCategory_callsFindActiveIds() {
        var pageable = PageRequest.of(0, 20);
        when(productRepository.findActiveIds("uzuk", 1L, null, null, false, pageable))
                .thenReturn(new PageImpl<>(List.of(10L)));
        when(productRepository.findByIdsWithDetails(List.of(10L)))
                .thenReturn(List.of(product));

        PageResponse<ProductDto> result = productService.getProducts(1L, "uzuk", null, null, false, pageable);

        assertThat(result.getContent()).hasSize(1);
        verify(productRepository).findActiveIds("uzuk", 1L, null, null, false, pageable);
        verify(productRepository).findByIdsWithDetails(List.of(10L));
    }

    @Test
    void getProducts_emptySearch_callsFindAll() {
        var pageable = PageRequest.of(0, 20);
        when(productRepository.findIdsByActiveTrueOrderByIdDesc(pageable))
                .thenReturn(new PageImpl<>(List.of(10L)));
        when(productRepository.findByIdsWithDetails(List.of(10L)))
                .thenReturn(List.of(product));

        PageResponse<ProductDto> result = productService.getProducts(null, "", null, null, false, pageable);

        assertThat(result.getContent()).hasSize(1);
        verify(productRepository).findIdsByActiveTrueOrderByIdDesc(pageable);
        verify(productRepository, never()).findActiveIds(any(), any(), any(), any(), anyBoolean(), any());
    }

    @Test
    void getProducts_nullSearch_callsFindAll() {
        var pageable = PageRequest.of(0, 20);
        when(productRepository.findIdsByActiveTrueOrderByIdDesc(pageable))
                .thenReturn(new PageImpl<>(List.of()));

        productService.getProducts(null, null, null, null, false, pageable);

        verify(productRepository).findIdsByActiveTrueOrderByIdDesc(pageable);
    }

    @Test
    void getProducts_categoryOnly_callsFindActiveIds() {
        var pageable = PageRequest.of(0, 20);
        when(productRepository.findActiveIds(null, 1L, null, null, false, pageable))
                .thenReturn(new PageImpl<>(List.of(10L)));
        when(productRepository.findByIdsWithDetails(List.of(10L)))
                .thenReturn(List.of(product));

        productService.getProducts(1L, null, null, null, false, pageable);

        verify(productRepository).findActiveIds(null, 1L, null, null, false, pageable);
        verify(productRepository).findByIdsWithDetails(List.of(10L));
        verify(productRepository, never()).findIdsByActiveTrueOrderByIdDesc(any());
    }

    @Test
    void getProducts_includeArchived_callsFindAllOrderByIdDesc() {
        var pageable = PageRequest.of(0, 20);
        when(productRepository.findIdsByOrderByIdDesc(pageable))
                .thenReturn(new PageImpl<>(List.of(10L)));
        when(productRepository.findByIdsWithDetails(List.of(10L)))
                .thenReturn(List.of(product));

        PageResponse<ProductDto> result = productService.getProducts(null, null, null, null, true, pageable);

        assertThat(result.getContent()).hasSize(1);
        verify(productRepository).findIdsByOrderByIdDesc(pageable);
        verify(productRepository, never()).findIdsByActiveTrueOrderByIdDesc(any());
    }

    // ── getArchivedProducts ────────────────────────────────────────────────────────

    @Test
    void getArchivedProducts_defaultSort_usesArchivedAtDesc() {
        var pageable = PageRequest.of(0, 20);
        when(productRepository.findArchivedIdsOrderByArchivedAtDesc(pageable))
                .thenReturn(new PageImpl<>(List.of(10L)));
        when(productRepository.findByIdsWithDetails(List.of(10L)))
                .thenReturn(List.of(product));

        PageResponse<ProductDto> result = productService.getArchivedProducts(null, pageable);

        assertThat(result.getContent()).hasSize(1);
        verify(productRepository).findArchivedIdsOrderByArchivedAtDesc(pageable);
        verify(productRepository).findByIdsWithDetails(List.of(10L));
    }

    @Test
    void getArchivedProducts_createdAsc_usesCreatedAtAsc() {
        var pageable = PageRequest.of(0, 20);
        when(productRepository.findArchivedIdsOrderByCreatedAtAsc(pageable))
                .thenReturn(new PageImpl<>(List.of(10L)));
        when(productRepository.findByIdsWithDetails(List.of(10L)))
                .thenReturn(List.of(product));

        productService.getArchivedProducts("created_asc", pageable);

        verify(productRepository).findArchivedIdsOrderByCreatedAtAsc(pageable);
        verify(productRepository, never()).findArchivedIdsOrderByArchivedAtDesc(any());
    }
}
