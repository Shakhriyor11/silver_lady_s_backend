package com.portfolio.silver_lady_s.pos.returns;

import com.portfolio.silver_lady_s.pos.returns.PosReturnDtos.*;
import com.portfolio.silver_lady_s.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Sotuvni topish (qaytarish ekrani), bekor qilish va qaytarish. Ruxsat — ikkala xodim roli; faollik servisda bazadan tekshiriladi.
 * 201 — yangi; 200 — shu uuid bilan oldin bajarilgan (saqlangan natija); 409 UUID_REUSED.
 */
@RestController
@RequestMapping("/api/pos/sales")
@RequiredArgsConstructor
public class PosReturnController {

    private final PosReturnService service;

    private static long actor() {
        return CurrentUser.principal().getUserId();
    }

    @GetMapping("/recent")
    public List<SaleDetailsResponse> recent(@RequestParam(defaultValue = "20") int limit) {
        return service.recent(actor(), limit);
    }

    @GetMapping("/by-receipt")
    public SaleDetailsResponse byReceipt(@RequestParam String receiptNo) {
        return service.byReceipt(actor(), receiptNo);
    }

    @GetMapping("/{id}")
    public SaleDetailsResponse details(@PathVariable long id) {
        return service.details(actor(), id);
    }

    @PostMapping("/{id}/void")
    public ResponseEntity<RefundResponse> voidSale(@PathVariable long id, @Valid @RequestBody VoidRequest req) {
        return reply(service.voidSale(actor(), id, req));
    }

    @PostMapping("/{id}/returns")
    public ResponseEntity<RefundResponse> returnItems(@PathVariable long id, @Valid @RequestBody ReturnRequest req) {
        return reply(service.returnItems(actor(), id, req));
    }

    private static ResponseEntity<RefundResponse> reply(PosReturnService.Done done) {
        return ResponseEntity.status(done.created() ? HttpStatus.CREATED : HttpStatus.OK).body(done.refund());
    }
}
