package com.portfolio.silver_lady_s.pos.settings;

import com.portfolio.silver_lady_s.pos.customer.PosFieldRule;
import com.portfolio.silver_lady_s.pos.settings.PosSettings.Cashback;
import com.portfolio.silver_lady_s.pos.settings.PosSettings.Returns;
import com.portfolio.silver_lady_s.pos.settings.PosSettings.Sales;
import com.portfolio.silver_lady_s.pos.settings.PosSettings.Shifts;
import com.portfolio.silver_lady_s.pos.settings.PosSettings.Shop;
import com.portfolio.silver_lady_s.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

/**
 * GET — ikkala rol; PUT — faqat POS_ADMIN (SecurityConfig) va servis ichida bazadan qayta tekshiriladi.
 * Har bir PUT yangilangan to'liq sozlamalarni qaytaradi. Bo'lim so'rovlarida har bir maydon majburiy
 * (tushib qolgan maydon jimgina "o'chirish" ga aylanib ketmasligi uchun).
 */
@RestController
@RequestMapping("/api/pos/settings")
@RequiredArgsConstructor
public class PosSettingsController {

    private final PosSettingsService service;

    private static long actor() {
        return CurrentUser.principal().getUserId();
    }

    public record SalesRequest(@NotNull Boolean mixedPaymentsEnabled) { }

    public record CashbackRequest(@NotNull BigDecimal percent, @NotNull Boolean spendEnabled,
                                  @NotNull Integer maxSpendPercent, @NotNull Integer expiryDays) { }

    public record ReturnsRequest(@NotNull Boolean voidReasonRequired, @NotNull Boolean returnReasonRequired,
                                 @NotNull Boolean restockOnReturn) { }

    public record ShiftsRequest(@NotNull Boolean required, @NotNull Boolean openingCashRequired,
                                @NotNull Boolean closingCountRequired, @NotNull Boolean showDifference,
                                @NotNull Boolean closeReport) { }

    public record ShopRequest(@NotNull String shopName, @NotNull String address, @NotNull String phone,
                              @NotNull String footer, @NotNull String website, @NotNull String telegram) { }

    @GetMapping
    public PosSettings get() {
        return service.get(actor());
    }

    @PutMapping("/sales")
    public PosSettings sales(@Valid @RequestBody SalesRequest r) {
        return service.updateSales(actor(), new Sales(r.mixedPaymentsEnabled()));
    }

    @PutMapping("/cashback")
    public PosSettings cashback(@Valid @RequestBody CashbackRequest r) {
        return service.updateCashback(actor(), new Cashback(r.percent(), r.spendEnabled(), r.maxSpendPercent(), r.expiryDays()));
    }

    @PutMapping("/returns")
    public PosSettings returns(@Valid @RequestBody ReturnsRequest r) {
        return service.updateReturns(actor(), new Returns(r.voidReasonRequired(), r.returnReasonRequired(), r.restockOnReturn()));
    }

    @PutMapping("/shifts")
    public PosSettings shifts(@Valid @RequestBody ShiftsRequest r) {
        return service.updateShifts(actor(), new Shifts(r.required(), r.openingCashRequired(), r.closingCountRequired(),
                r.showDifference(), r.closeReport()));
    }

    @PutMapping("/shop")
    public PosSettings shop(@Valid @RequestBody ShopRequest r) {
        return service.updateShop(actor(), new Shop(r.shopName(), r.address(), r.phone(), r.footer(), r.website(), r.telegram()));
    }

    @PutMapping("/customer-fields")
    public PosSettings customerFields(@RequestBody List<@Valid PosFieldRule> rules) {
        return service.updateCustomerFields(actor(), rules);
    }
}
