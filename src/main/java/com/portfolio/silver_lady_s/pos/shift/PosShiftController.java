package com.portfolio.silver_lady_s.pos.shift;

import com.portfolio.silver_lady_s.pos.shift.PosShiftDtos.*;
import com.portfolio.silver_lady_s.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Smenalar. Ruxsat (SecurityConfig): ikkala rol; ro'yxat — faqat super-admin (servisda bazadan tekshiriladi). */
@RestController
@RequestMapping("/api/pos/shifts")
@RequiredArgsConstructor
public class PosShiftController {

    private final PosShiftService service;

    private static long actor() {
        return CurrentUser.principal().getUserId();
    }

    /** Joriy ochiq smena; yo'q bo'lsa 204 */
    @GetMapping("/current")
    public ResponseEntity<ShiftResponse> current() {
        return service.current(actor()).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ShiftResponse open(@Valid @RequestBody OpenRequest req) {
        return service.open(actor(), req);
    }

    @PostMapping("/{id}/close")
    public ShiftReportResponse close(@PathVariable long id, @Valid @RequestBody CloseRequest req) {
        return service.close(actor(), id, req);
    }

    @GetMapping("/{id}/report")
    public ShiftReportResponse report(@PathVariable long id) {
        return service.report(actor(), id);
    }

    @GetMapping
    public List<ShiftResponse> recent(@RequestParam(defaultValue = "50") int limit) {
        return service.recent(actor(), limit);
    }
}
