package com.portfolio.silver_lady_s.pos.sale;

import com.portfolio.silver_lady_s.pos.sale.PosSaleDtos.QuoteRequest;
import com.portfolio.silver_lady_s.pos.sale.PosSaleDtos.QuoteResponse;
import com.portfolio.silver_lady_s.pos.sale.PosSaleDtos.SaleRequest;
import com.portfolio.silver_lady_s.pos.sale.PosSaleDtos.SaleResponse;
import com.portfolio.silver_lady_s.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Sotuv. Ruxsat (SecurityConfig): POS_ADMIN va POS_CASHIER; faollik servis ichida bazadan qayta tekshiriladi. */
@RestController
@RequestMapping("/api/pos/sales")
@RequiredArgsConstructor
public class PosSaleController {

    private final PosSaleService service;

    /** Savat hisobi (hech narsa yozilmaydi): narxlar, chegirmalar, cashback, mavjud qoldiq */
    @PostMapping("/quote")
    public QuoteResponse quote(@Valid @RequestBody QuoteRequest req) {
        return service.quote(CurrentUser.principal().getUserId(), req);
    }

    /** 201 — yangi sotuv; 200 — shu uuid bilan sotuv oldin yozilgan edi (saqlangan natija); 409 — PRICE_CHANGED, INSUFFICIENT_STOCK, UUID_REUSED */
    @PostMapping
    public ResponseEntity<SaleResponse> complete(@Valid @RequestBody SaleRequest req) {
        var result = service.complete(CurrentUser.principal().getUserId(), req);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.sale());
    }
}
