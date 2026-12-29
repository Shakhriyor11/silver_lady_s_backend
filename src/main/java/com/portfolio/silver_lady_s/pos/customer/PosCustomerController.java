package com.portfolio.silver_lady_s.pos.customer;

import com.portfolio.silver_lady_s.exception.BadRequestException;
import com.portfolio.silver_lady_s.pos.customer.PosCustomerDtos.CustomerRequest;
import com.portfolio.silver_lady_s.pos.customer.PosCustomerDtos.CustomerResponse;
import com.portfolio.silver_lady_s.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Mijozlar. Ruxsat (SecurityConfig): POS_ADMIN va POS_CASHIER; faolligi servis ichida bazadan qayta tekshiriladi. */
@RestController
@RequestMapping("/api/pos/customers")
@RequiredArgsConstructor
public class PosCustomerController {

    private final PosCustomerService service;

    private static long actor() {
        return CurrentUser.principal().getUserId();
    }

    /** {@code ?q=} — telefon bo'lagi yoki ism; {@code ?phoneEnding=1234} — telefon shu raqamlar bilan tugaydi (4–8 ta) */
    @GetMapping
    public List<CustomerResponse> search(@RequestParam(required = false) String q,
                                         @RequestParam(required = false) String phoneEnding) {
        if (q != null && phoneEnding != null) {
            throw new BadRequestException("q va phoneEnding birga berilmaydi");
        }
        List<PosCustomer> found = phoneEnding != null
                ? service.findByPhoneEnding(actor(), phoneEnding)
                : service.search(actor(), q);
        return found.stream().map(CustomerResponse::of).toList();
    }

    /** To'liq telefon bo'yicha aniq mijoz; topilmasa 404 */
    @GetMapping("/by-phone")
    public CustomerResponse byPhone(@RequestParam String phone) {
        return CustomerResponse.of(service.getByPhone(actor(), phone));
    }

    @GetMapping("/{id}")
    public CustomerResponse get(@PathVariable long id) {
        return CustomerResponse.of(service.get(actor(), id));
    }

    /** Balans va cashback daftari tarixi (oxirgi 500 ta yozuv) */
    @GetMapping("/{id}/cashback")
    public PosCustomerDtos.CashbackResponse cashback(@PathVariable long id) {
        return service.cashback(actor(), id);
    }

    /** 201 — yangi yaratildi; 200 — shu {@code uuid} bilan mijoz allaqachon bor edi (takror yuborish) */
    @PostMapping
    public ResponseEntity<CustomerResponse> create(@Valid @RequestBody CustomerRequest req) {
        var result = service.create(actor(), req);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(CustomerResponse.of(result.customer()));
    }

    @PutMapping("/{id}")
    public CustomerResponse update(@PathVariable long id, @Valid @RequestBody CustomerRequest req) {
        return CustomerResponse.of(service.update(actor(), id, req));
    }
}
