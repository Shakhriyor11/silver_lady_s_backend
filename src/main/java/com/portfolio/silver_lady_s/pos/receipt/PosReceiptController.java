package com.portfolio.silver_lady_s.pos.receipt;

import com.portfolio.silver_lady_s.pos.receipt.PosReceiptDtos.PrintLogRequest;
import com.portfolio.silver_lady_s.pos.receipt.PosReceiptDtos.ReceiptResponse;
import com.portfolio.silver_lady_s.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Chek: ruxsat (SecurityConfig) — /api/pos/sales/** qoidasi, ikkala xodim roli. */
@RestController
@RequestMapping("/api/pos/sales/{id}")
@RequiredArgsConstructor
public class PosReceiptController {

    private final PosReceiptService service;

    @GetMapping("/receipt")
    public ReceiptResponse receipt(@PathVariable long id) {
        return service.receipt(CurrentUser.principal().getUserId(), id);
    }

    @PostMapping("/prints")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logPrint(@PathVariable long id, @Valid @RequestBody PrintLogRequest req) {
        service.logPrint(CurrentUser.principal().getUserId(), id, req);
    }
}
