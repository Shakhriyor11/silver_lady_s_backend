package com.portfolio.silver_lady_s.service.impl;

import com.portfolio.silver_lady_s.dto.PageResponse;
import com.portfolio.silver_lady_s.dto.pos.PosCatalogItemDto;
import com.portfolio.silver_lady_s.dto.pos.PosLowStockItemDto;
import com.portfolio.silver_lady_s.dto.pos.PosStockConflictDto;
import com.portfolio.silver_lady_s.dto.pos.PosStockEventRequest;
import com.portfolio.silver_lady_s.dto.pos.PosStockEventResult;
import com.portfolio.silver_lady_s.entity.PosStockEvent;
import com.portfolio.silver_lady_s.entity.Product;
import com.portfolio.silver_lady_s.entity.ProductSizeEntry;
import com.portfolio.silver_lady_s.exception.NotFoundException;
import com.portfolio.silver_lady_s.repository.PosStockEventRepository;
import com.portfolio.silver_lady_s.repository.ProductRepository;
import com.portfolio.silver_lady_s.service.PosService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Kassa (POS) bilan sinxronlash.
 * Qoidalar:
 *  - har bir hodisa alohida tranzaksiyada: bittasining xatosi boshqalarini bekor qilmaydi;
 *  - eventId bo'yicha idempotent: takroriy so'rov saqlangan natijani qaytaradi, qoldiq qayta o'zgarmaydi;
 *  - saytdagi qoldiq manfiy bo'lmaydi: yetmasa 0 da to'xtatiladi, yetmagan miqdor shortfall sifatida yoziladi;
 *  - qoldiq app.pos.low-stock-threshold dan oshmasa lowStock=true.
 */
@Service
@Slf4j
public class PosServiceImpl implements PosService {

    private final ProductRepository productRepository;
    private final PosStockEventRepository eventRepository;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final int lowStockThreshold;

    public PosServiceImpl(ProductRepository productRepository,
                          PosStockEventRepository eventRepository,
                          PlatformTransactionManager transactionManager,
                          @Value("${app.pos.low-stock-threshold:2}") int lowStockThreshold) {
        this.productRepository = productRepository;
        this.eventRepository = eventRepository;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = Clock.systemUTC();
        this.lowStockThreshold = lowStockThreshold;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<PosCatalogItemDto> getCatalog(Pageable pageable) {
        Page<Long> idPage = productRepository.findIdsByOrderByIdDesc(pageable);
        List<Long> ids = idPage.getContent();
        if (ids.isEmpty()) return new PageResponse<>(new PageImpl<>(List.of(), pageable, idPage.getTotalElements()));

        Map<Long, Product> byId = productRepository.findByIdsWithDetails(ids).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        List<PosCatalogItemDto> items = ids.stream()
                .map(byId::get).filter(Objects::nonNull).map(PosCatalogItemDto::from).toList();
        return new PageResponse<>(new PageImpl<>(items, pageable, idPage.getTotalElements()));
    }

    @Override
    public List<PosStockEventResult> processStockEvents(Long deviceUserId, List<PosStockEventRequest> events) {
        List<PosStockEventResult> results = new ArrayList<>(events.size());
        for (PosStockEventRequest event : events) {
            results.add(processOne(deviceUserId, event));
        }
        return results;
    }

    @Override
    @Transactional(readOnly = true)
    public PosStockEventResult getStockEvent(UUID eventId) {
        return eventRepository.findById(eventId)
                .map(e -> PosStockEventResult.of(e, true, lowStockThreshold))
                .orElseThrow(() -> new NotFoundException("Stock event not found: " + eventId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<PosLowStockItemDto> getLowStock() {
        return productRepository.findLowStock(lowStockThreshold).stream()
                .map(r -> new PosLowStockItemDto(
                        ((Number) r[0]).longValue(),
                        (String) r[1],
                        (String) r[2],
                        r[3] == null ? null : ((Number) r[3]).longValue(),
                        (String) r[4],
                        ((Number) r[5]).intValue()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<PosStockConflictDto> getConflicts(int limit) {
        return eventRepository.findConflicts(PageRequest.of(0, limit)).stream()
                .map(PosStockConflictDto::from)
                .toList();
    }

    private PosStockEventResult processOne(Long deviceUserId, PosStockEventRequest req) {
        try {
            return tx.execute(status -> {
                var existing = eventRepository.findById(req.eventId());
                if (existing.isPresent()) {
                    return duplicateOrMismatch(existing.get(), req);
                }
                PosStockEvent event = apply(deviceUserId, req);
                eventRepository.saveAndFlush(event);
                return PosStockEventResult.of(event, false, lowStockThreshold);
            });
        } catch (DataIntegrityViolationException e) {
            // Xuddi shu eventId parallel so'rovda bizdan oldin yozildi — bizning tranzaksiya rollback bo'ldi
            log.info("Parallel duplicate POS stock event {}", req.eventId());
            return tx.execute(status -> eventRepository.findById(req.eventId())
                    .map(existing -> duplicateOrMismatch(existing, req))
                    .orElseThrow(() -> e));
        }
    }

    private PosStockEventResult duplicateOrMismatch(PosStockEvent existing, PosStockEventRequest req) {
        boolean same = existing.getProductId().equals(req.productId())
                && Objects.equals(existing.getSizeEntryId(), req.sizeEntryId())
                && existing.getReason() == req.reason()
                && existing.getRequestedDelta() == req.delta();
        if (!same) {
            log.warn("POS stock event {} reused with different payload", req.eventId());
            return PosStockEventResult.rejected(req.eventId(), "eventId already used with different data");
        }
        return PosStockEventResult.of(existing, true, lowStockThreshold);
    }

    private PosStockEvent apply(Long deviceUserId, PosStockEventRequest req) {
        PosStockEvent event = new PosStockEvent();
        event.setEventId(req.eventId());
        event.setDeviceUserId(deviceUserId);
        event.setProductId(req.productId());
        event.setSizeEntryId(req.sizeEntryId());
        event.setReason(req.reason());
        event.setRequestedDelta(req.delta());
        event.setOccurredAt(req.occurredAt());
        event.setReceivedAt(clock.instant());

        // Sayt buyurtmalari bilan bir xil qulf (SELECT … FOR UPDATE) — parallel o'zgarishlar ketma-ket bajariladi
        Product product = productRepository.findAllByIdsForUpdate(List.of(req.productId())).stream()
                .findFirst().orElse(null);
        if (product == null) {
            return reject(event, "Product not found");
        }

        ProductSizeEntry entry = null;
        if (!product.getSizeEntries().isEmpty()) {
            if (req.sizeEntryId() == null) {
                return reject(event, "Size is required for this product");
            }
            entry = product.getSizeEntries().stream()
                    .filter(e -> e.getId().equals(req.sizeEntryId()))
                    .findFirst().orElse(null);
            if (entry == null) {
                return reject(event, "Size not found for this product");
            }
        } else if (req.sizeEntryId() != null) {
            return reject(event, "Product has no sizes");
        }

        int current = entry != null ? entry.getQuantity() : product.getStockQuantity();
        int applied = req.delta() < 0 ? Math.max(req.delta(), -current) : req.delta();
        int shortfall = applied - req.delta();
        int resulting = current + applied;

        if (entry != null) {
            entry.setQuantity(resulting);
        }
        product.setStockQuantity(entry != null
                ? Math.max(0, product.getStockQuantity() + applied)
                : resulting);

        event.setAppliedDelta(applied);
        event.setShortfall(shortfall);
        event.setResultingQuantity(resulting);
        event.setStatus(PosStockEvent.Status.APPLIED);
        if (shortfall > 0) {
            event.setMessage("Insufficient stock on site: " + shortfall + " not deducted");
            log.warn("POS stock shortfall: product={} size={} shortfall={}", req.productId(), req.sizeEntryId(), shortfall);
        }
        return event;
    }

    private static PosStockEvent reject(PosStockEvent event, String message) {
        event.setAppliedDelta(0);
        event.setShortfall(0);
        event.setStatus(PosStockEvent.Status.REJECTED);
        event.setMessage(message);
        return event;
    }
}
