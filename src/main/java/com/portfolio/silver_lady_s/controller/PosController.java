package com.portfolio.silver_lady_s.controller;

import com.portfolio.silver_lady_s.dto.PageResponse;
import com.portfolio.silver_lady_s.dto.pos.PosCatalogItemDto;
import com.portfolio.silver_lady_s.pos.catalog.PosCatalogService;
import com.portfolio.silver_lady_s.dto.pos.PosLowStockItemDto;
import com.portfolio.silver_lady_s.dto.pos.PosStockConflictDto;
import com.portfolio.silver_lady_s.dto.pos.PosStockEventBatchRequest;
import com.portfolio.silver_lady_s.dto.pos.PosStockEventResult;
import com.portfolio.silver_lady_s.security.CurrentUser;
import com.portfolio.silver_lady_s.service.PosService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Do'kon kassasi uchun API. Ruxsatlar SecurityConfig'da: /api/pos/** — POS roli,
 * low-stock va conflicts — ADMIN yoki POS. Mijoz va sotuv ma'lumotlari bu yerga kelmaydi —
 * faqat mahsulot miqdori o'zgarishi.
 */
@RestController
@RequestMapping("/api/pos")
@RequiredArgsConstructor
@Validated
public class PosController {

    private final PosService posService;
    private final PosCatalogService catalogService;

    @GetMapping("/catalog")
    public PageResponse<PosCatalogItemDto> getCatalog(
            @RequestParam(defaultValue = "0")   @Min(0)          int page,
            @RequestParam(defaultValue = "200") @Min(1) @Max(500) int size
    ) {
        // Xodimlar (POS_ADMIN/POS_CASHIER): tannarx faqat adminga. Eski "POS" qurilma roli avvalgidek to'liq oladi.
        var role = staffRole();
        if (role == null) return posService.getCatalog(PageRequest.of(page, size));
        return catalogService.page(page, size, role.equals("ROLE_POS_ADMIN"));
    }

    /** since — oldingi javobdagi serverTime (ISO-8601). tooMany=true bo'lsa to'liq yangilang */
    @GetMapping("/catalog/changes")
    public PosCatalogService.Changes getCatalogChanges(@RequestParam java.time.Instant since) {
        var role = staffRole();
        if (role == null) throw new org.springframework.security.access.AccessDeniedException("Faqat xodimlar uchun");
        return catalogService.changes(since, role.equals("ROLE_POS_ADMIN"));
    }

    @GetMapping("/catalog/ids")
    public PosCatalogService.Ids getCatalogIds() {
        if (staffRole() == null) throw new org.springframework.security.access.AccessDeniedException("Faqat xodimlar uchun");
        return catalogService.ids();
    }

    private static String staffRole() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return null;
        for (var a : auth.getAuthorities()) {
            if (a.getAuthority().equals("ROLE_POS_ADMIN") || a.getAuthority().equals("ROLE_POS_CASHIER")) return a.getAuthority();
        }
        return null;
    }

    @PostMapping("/stock-events")
    public List<PosStockEventResult> postStockEvents(@Valid @RequestBody PosStockEventBatchRequest req) {
        return posService.processStockEvents(CurrentUser.principal().getUserId(), req.events());
    }

    @GetMapping("/stock-events/{eventId}")
    public PosStockEventResult getStockEvent(@PathVariable UUID eventId) {
        return posService.getStockEvent(eventId);
    }

    @GetMapping("/low-stock")
    public List<PosLowStockItemDto> getLowStock() {
        return posService.getLowStock();
    }

    @GetMapping("/conflicts")
    public List<PosStockConflictDto> getConflicts(
            @RequestParam(defaultValue = "100") @Min(1) @Max(500) int limit
    ) {
        return posService.getConflicts(limit);
    }
}
