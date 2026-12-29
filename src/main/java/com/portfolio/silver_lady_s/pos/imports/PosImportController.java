package com.portfolio.silver_lady_s.pos.imports;

import com.portfolio.silver_lady_s.pos.imports.PosImportDtos.Payload;
import com.portfolio.silver_lady_s.pos.imports.PosImportDtos.Report;
import com.portfolio.silver_lady_s.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * Bir martalik import. Ruxsat: SAYT {@code ADMIN} akkaunti (SecurityConfig) — server bo'sh bo'lgani uchun hali POS xodimi yo'q,
 * shuning uchun import POS roliga bog'lanmaydi. Avval {@code dryRun=true} bilan sinab ko'ring (hech narsa saqlanmaydi).
 */
@RestController
@RequestMapping("/api/pos/admin")
@RequiredArgsConstructor
public class PosImportController {

    private final PosImportService service;

    @PostMapping("/import")
    public Report importOldDatabase(@RequestParam(defaultValue = "true") boolean dryRun, @Valid @RequestBody Payload payload) {
        return service.run(payload, dryRun, CurrentUser.principal().getUserId());
    }
}
