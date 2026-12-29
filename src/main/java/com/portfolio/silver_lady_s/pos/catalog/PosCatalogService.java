package com.portfolio.silver_lady_s.pos.catalog;

import com.portfolio.silver_lady_s.dto.PageResponse;
import com.portfolio.silver_lady_s.dto.pos.PosCatalogItemDto;
import com.portfolio.silver_lady_s.entity.Product;
import com.portfolio.silver_lady_s.repository.CategoryRepository;
import com.portfolio.silver_lady_s.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Kassa katalogi (xodimlar uchun). Tannarx faqat super-admin javobida: kassir uchun {@code withoutCost()}.
 * <p>
 * "O'zgarganlar" oqimi: {@code serverTime} — serverning hozirgi vaqtidan {@link #OVERLAP} oldin. Sabab: {@code updated_at}
 * tranzaksiya BOSHLANGAN vaqtni olishi mumkin (trigger now()), commit esa keyin bo'ladi — aniq "hozir"ni watermark qilsak,
 * shu oraliqda commit bo'lgan o'zgarish yo'qolardi. Kassa o'zgarganlarni id bo'yicha qayta yozadi (idempotent), shuning
 * uchun bir necha soniya takror kelishi zarar emas.
 */
@Service
@RequiredArgsConstructor
public class PosCatalogService {

    static final Duration OVERLAP = Duration.ofSeconds(60);
    static final int MAX_CHANGES = 1000;

    public record Changes(Instant serverTime, boolean tooMany, List<PosCatalogItemDto> items, List<CategoryNode> categoryTree) {
    }

    public record Ids(Instant serverTime, List<Long> ids, List<CategoryNode> categoryTree) {
    }

    /** Saytdagi kategoriya: parentId null — ota (yuqori daraja). Ro'yxat saytdagi tartibda (sortOrder, id). */
    public record CategoryNode(Long id, String name, Long parentId) {
    }

    private final ProductRepository products;
    private final CategoryRepository categories;
    private final Clock posClock;

    @Transactional(readOnly = true)
    public PageResponse<PosCatalogItemDto> page(int page, int size, boolean withCost) {
        Pageable pageable = PageRequest.of(page, size);
        var idPage = products.findIdsByOrderByIdDesc(pageable);
        List<PosCatalogItemDto> items = load(idPage.getContent(), withCost);
        return new PageResponse<>(new PageImpl<>(items, pageable, idPage.getTotalElements()));
    }

    @Transactional(readOnly = true)
    public Changes changes(Instant since, boolean withCost) {
        Instant serverTime = posClock.instant().minus(OVERLAP);
        // MAX_CHANGES + 1 ta so'raymiz: ko'p bo'lsa kassa to'liq yangilashga o'tadi
        List<Long> ids = products.findIdsUpdatedSince(since, PageRequest.of(0, MAX_CHANGES + 1));
        if (ids.size() > MAX_CHANGES) return new Changes(serverTime, true, List.of(), categoryTree());
        return new Changes(serverTime, false, load(ids, withCost), categoryTree());
    }

    /** Hamma mahsulot id'lari (arxivdagilar ham): kassa ro'yxatida bo'lmagani saytdan olib tashlangan */
    @Transactional(readOnly = true)
    public Ids ids() {
        return new Ids(posClock.instant().minus(OVERLAP), products.findAllIds(), categoryTree());
    }

    /** Daraxt kichik (o'nlab qator) — har javobda to'liq yuboriladi, shuning uchun nom/tartib/ota o'zgarishi alohida kuzatilmaydi */
    private List<CategoryNode> categoryTree() {
        return categories.findAll(Sort.by("sortOrder", "id")).stream()
                .map(c -> new CategoryNode(c.getId(), PosCatalogItemDto.uzOrDefault(c.getNameUz(), c.getName()),
                        c.getParent() == null ? null : c.getParent().getId()))
                .toList();
    }

    private List<PosCatalogItemDto> load(List<Long> ids, boolean withCost) {
        if (ids.isEmpty()) return List.of();
        Map<Long, Product> byId = products.findByIdsWithDetails(ids).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        return ids.stream().map(byId::get).filter(p -> p != null).map(PosCatalogItemDto::from)
                .map(d -> withCost ? d : d.withoutCost()).toList();
    }
}
