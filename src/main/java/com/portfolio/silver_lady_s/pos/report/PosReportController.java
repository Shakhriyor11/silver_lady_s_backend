package com.portfolio.silver_lady_s.pos.report;

import com.portfolio.silver_lady_s.pos.report.PosReportDtos.*;
import com.portfolio.silver_lady_s.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** {@code from}/{@code to} — do'kon vaqt zonasidagi kunlar (YYYY-MM-DD), ikkalasi ham kiradi. Faqat POS_ADMIN (SecurityConfig + servis). */
@RestController
@RequestMapping("/api/pos/reports")
@RequiredArgsConstructor
public class PosReportController {

    private final PosReportService service;

    private static long actor() {
        return CurrentUser.principal().getUserId();
    }

    @GetMapping("/summary")
    public SalesSummary summary(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.summary(actor(), from, to);
    }

    @GetMapping("/products")
    public List<ProductSales> products(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                       @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                       @RequestParam(defaultValue = "20") int limit) {
        return service.topProducts(actor(), from, to, limit);
    }

    @GetMapping("/cashiers")
    public List<CashierSales> cashiers(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                       @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.byCashier(actor(), from, to);
    }

    @GetMapping("/profit")
    public ProfitSummary profit(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.profit(actor(), from, to);
    }

    @GetMapping("/profit/products")
    public List<ProfitRow> profitProducts(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                          @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.productProfit(actor(), from, to);
    }
}
