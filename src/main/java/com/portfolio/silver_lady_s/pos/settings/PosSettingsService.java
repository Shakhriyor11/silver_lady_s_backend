package com.portfolio.silver_lady_s.pos.settings;

import com.portfolio.silver_lady_s.exception.BadRequestException;
import com.portfolio.silver_lady_s.pos.auth.PosActors;
import com.portfolio.silver_lady_s.pos.common.PosAuditRepository;
import com.portfolio.silver_lady_s.pos.customer.PosCustomerField;
import com.portfolio.silver_lady_s.pos.customer.PosCustomerRepository;
import com.portfolio.silver_lady_s.pos.customer.PosFieldRule;
import com.portfolio.silver_lady_s.pos.settings.PosSettings.Cashback;
import com.portfolio.silver_lady_s.pos.settings.PosSettings.Returns;
import com.portfolio.silver_lady_s.pos.settings.PosSettings.Sales;
import com.portfolio.silver_lady_s.pos.settings.PosSettings.Shifts;
import com.portfolio.silver_lady_s.pos.settings.PosSettings.Shop;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Savdo, cashback, qaytarish va smena qoidalari, chekdagi do'kon ma'lumoti, mijoz maydon qoidalari.
 * O'qish — har qanday faol xodim; o'zgartirish — faqat super-admin (rol bazadan qayta tekshiriladi).
 * Boshqa servislar (sotuv, qaytarish, smena) qoidalarni {@link #sales()}, {@link #cashback()}, {@link #returns()}, {@link #shifts()}
 * orqali oladi — har safar bazadan, kesh yo'q (sozlama o'zgarsa darhol amal qiladi).
 */
@Service
@RequiredArgsConstructor
public class PosSettingsService {

    // Kalit nomlari kassaning lokal bazasidagi bilan bir xil
    static final String MIXED_PAYMENTS_ENABLED = "mixed_payments_enabled";
    static final String CASHBACK_PERCENT = "cashback_percent";
    static final String CASHBACK_SPEND_ENABLED = "cashback_spend_enabled";
    static final String CASHBACK_MAX_SPEND_PERCENT = "cashback_max_spend_percent";
    static final String CASHBACK_EXPIRY_DAYS = "cashback_expiry_days";
    static final String VOID_REASON_REQUIRED = "void_reason_required";
    static final String RETURN_REASON_REQUIRED = "return_reason_required";
    static final String RETURN_RESTOCK = "return_restock";
    static final String SHIFT_REQUIRED = "shift_required";
    static final String SHIFT_OPENING_CASH_REQUIRED = "shift_opening_cash_required";
    static final String SHIFT_CLOSING_COUNT_REQUIRED = "shift_closing_count_required";
    static final String SHIFT_SHOW_DIFFERENCE = "shift_show_difference";
    static final String SHIFT_CLOSE_REPORT = "shift_close_report";
    static final String SHOP_NAME = "receipt_shop_name";
    static final String SHOP_ADDRESS = "receipt_address";
    static final String SHOP_PHONE = "receipt_phone";
    static final String SHOP_FOOTER = "receipt_footer";
    static final String SHOP_WEBSITE = "receipt_website";
    static final String SHOP_TELEGRAM = "receipt_telegram";

    public static final Cashback DEFAULT_CASHBACK = new Cashback(BigDecimal.ZERO, true, 50, 365);
    public static final Shop DEFAULT_SHOP = new Shop("Silver Lady S", "Chilonzor 6-mavze\nBunyodkor savdo markazi",
            "+998 33 111 11 77", "Xaridingiz uchun rahmat!", "silverladys.uz", "@silver_lady_s");

    private final PosSettingsRepository repo;
    private final PosCustomerRepository customers;
    private final PosActors actors;
    private final PosAuditRepository audit;

    // ── o'qish ───────────────────────────────────────────────────────────────────────────────────────────────────
    public PosSettings get(long actorId) {
        actors.active(actorId);
        return load();
    }

    public Sales sales() {
        return sales(repo.all());
    }

    public Cashback cashback() {
        return cashback(repo.all());
    }

    public Returns returns() {
        return returns(repo.all());
    }

    public Shifts shifts() {
        return shifts(repo.all());
    }

    private PosSettings load() {
        Map<String, String> m = repo.all();
        return new PosSettings(sales(m), cashback(m), returns(m), shifts(m), shop(m), customers.findFieldRules());
    }

    private static Sales sales(Map<String, String> m) {
        return new Sales(bool(m, MIXED_PAYMENTS_ENABLED, false));
    }

    private static Cashback cashback(Map<String, String> m) {
        Cashback d = DEFAULT_CASHBACK;
        return new Cashback(
                m.containsKey(CASHBACK_PERCENT) ? new BigDecimal(m.get(CASHBACK_PERCENT)) : d.percent(),
                bool(m, CASHBACK_SPEND_ENABLED, d.spendEnabled()),
                m.containsKey(CASHBACK_MAX_SPEND_PERCENT) ? Integer.parseInt(m.get(CASHBACK_MAX_SPEND_PERCENT)) : d.maxSpendPercent(),
                m.containsKey(CASHBACK_EXPIRY_DAYS) ? Integer.parseInt(m.get(CASHBACK_EXPIRY_DAYS)) : d.expiryDays());
    }

    private static Returns returns(Map<String, String> m) {
        return new Returns(bool(m, VOID_REASON_REQUIRED, true), bool(m, RETURN_REASON_REQUIRED, true), bool(m, RETURN_RESTOCK, true));
    }

    private static Shifts shifts(Map<String, String> m) {
        return new Shifts(bool(m, SHIFT_REQUIRED, false), bool(m, SHIFT_OPENING_CASH_REQUIRED, true),
                bool(m, SHIFT_CLOSING_COUNT_REQUIRED, true), bool(m, SHIFT_SHOW_DIFFERENCE, true), bool(m, SHIFT_CLOSE_REPORT, true));
    }

    private static Shop shop(Map<String, String> m) {
        Shop d = DEFAULT_SHOP;
        return new Shop(m.getOrDefault(SHOP_NAME, d.shopName()), m.getOrDefault(SHOP_ADDRESS, d.address()),
                m.getOrDefault(SHOP_PHONE, d.phone()), m.getOrDefault(SHOP_FOOTER, d.footer()),
                m.getOrDefault(SHOP_WEBSITE, d.website()), m.getOrDefault(SHOP_TELEGRAM, d.telegram()));
    }

    private static boolean bool(Map<String, String> m, String key, boolean fallback) {
        return m.containsKey(key) ? Boolean.parseBoolean(m.get(key)) : fallback;
    }

    // ── o'zgartirish (faqat super-admin) ──────────────────────────────────────────────────────────────────────────
    @Transactional
    public PosSettings updateSales(long actorId, Sales s) {
        actors.admin(actorId);
        write(actorId, "sales=" + s, Map.of(MIXED_PAYMENTS_ENABLED, String.valueOf(s.mixedPaymentsEnabled())));
        return load();
    }

    /** Yangi qiymatlar faqat keyingi sotuvlarga ta'sir qiladi — oldingi sotuvlar qayta hisoblanmaydi */
    @Transactional
    public PosSettings updateCashback(long actorId, Cashback s) {
        actors.admin(actorId);
        if (s.percent() == null || s.percent().signum() < 0 || s.percent().compareTo(BigDecimal.valueOf(100)) > 0
                || s.percent().stripTrailingZeros().scale() > 2) {
            throw new BadRequestException("Cashback foizi 0 dan 100 gacha, ko'pi bilan 2 xonali kasr bo'lsin");
        }
        if (s.maxSpendPercent() < 0 || s.maxSpendPercent() > 100) {
            throw new BadRequestException("Cashback bilan to'lash chegarasi 0 dan 100% gacha bo'lsin");
        }
        if (s.expiryDays() < 0 || s.expiryDays() > 3650) {
            throw new BadRequestException("Amal qilish muddati 0 (muddatsiz) dan 3650 kungacha bo'lsin");
        }
        Map<String, String> values = new LinkedHashMap<>();
        values.put(CASHBACK_PERCENT, s.percent().stripTrailingZeros().toPlainString());
        values.put(CASHBACK_SPEND_ENABLED, String.valueOf(s.spendEnabled()));
        values.put(CASHBACK_MAX_SPEND_PERCENT, String.valueOf(s.maxSpendPercent()));
        values.put(CASHBACK_EXPIRY_DAYS, String.valueOf(s.expiryDays()));
        write(actorId, "cashback=" + s, values);
        return load();
    }

    @Transactional
    public PosSettings updateReturns(long actorId, Returns r) {
        actors.admin(actorId);
        Map<String, String> values = new LinkedHashMap<>();
        values.put(VOID_REASON_REQUIRED, String.valueOf(r.voidReasonRequired()));
        values.put(RETURN_REASON_REQUIRED, String.valueOf(r.returnReasonRequired()));
        values.put(RETURN_RESTOCK, String.valueOf(r.restockOnReturn()));
        write(actorId, "returns=" + r, values);
        return load();
    }

    @Transactional
    public PosSettings updateShifts(long actorId, Shifts s) {
        actors.admin(actorId);
        Map<String, String> values = new LinkedHashMap<>();
        values.put(SHIFT_REQUIRED, String.valueOf(s.required()));
        values.put(SHIFT_OPENING_CASH_REQUIRED, String.valueOf(s.openingCashRequired()));
        values.put(SHIFT_CLOSING_COUNT_REQUIRED, String.valueOf(s.closingCountRequired()));
        values.put(SHIFT_SHOW_DIFFERENCE, String.valueOf(s.showDifference()));
        values.put(SHIFT_CLOSE_REPORT, String.valueOf(s.closeReport()));
        write(actorId, "shifts=" + s, values);
        return load();
    }

    @Transactional
    public PosSettings updateShop(long actorId, Shop s) {
        actors.admin(actorId);
        String name = s.shopName() == null ? "" : s.shopName().trim();
        if (name.isEmpty()) throw new BadRequestException("Do'kon nomi bo'sh bo'lmasin");
        Map<String, String> values = new LinkedHashMap<>();
        values.put(SHOP_NAME, limit(name, 100, "Do'kon nomi"));
        values.put(SHOP_ADDRESS, limit(trimOrEmpty(s.address()), 300, "Manzil"));
        values.put(SHOP_PHONE, limit(trimOrEmpty(s.phone()), 50, "Telefon"));
        values.put(SHOP_FOOTER, limit(trimOrEmpty(s.footer()), 300, "Minnatdorchilik matni"));
        values.put(SHOP_WEBSITE, limit(trimOrEmpty(s.website()), 100, "Veb-sayt"));
        values.put(SHOP_TELEGRAM, limit(trimOrEmpty(s.telegram()), 100, "Telegram"));
        write(actorId, "shop info", values);
        return load();
    }

    /** Qisman yangilash mumkin (faqat berilgan maydonlar); telefon har doim majburiy */
    @Transactional
    public PosSettings updateCustomerFields(long actorId, List<PosFieldRule> rules) {
        actors.admin(actorId);
        Set<PosCustomerField> seen = EnumSet.noneOf(PosCustomerField.class);
        for (PosFieldRule rule : rules) {
            if (!seen.add(rule.field())) throw new BadRequestException("Maydon takrorlangan: " + rule.field());
            if (rule.field() == PosCustomerField.PHONE && !rule.required()) {
                throw new BadRequestException("Telefon raqami har doim majburiy");
            }
        }
        rules.forEach(customers::updateFieldRule);
        audit.log(actorId, "CUSTOMER_FIELD_RULES_UPDATED", "settings", null, rules.toString());
        return load();
    }

    private void write(long actorId, String auditDetails, Map<String, String> values) {
        values.forEach((k, v) -> repo.put(k, v, actorId));
        audit.log(actorId, "SETTING_CHANGED", "settings", null, auditDetails);
    }

    private static String trimOrEmpty(String v) {
        return v == null ? "" : v.trim();
    }

    private static String limit(String value, int max, String label) {
        if (value.length() > max) throw new BadRequestException(label + " " + max + " belgidan oshmasin");
        return value;
    }
}
