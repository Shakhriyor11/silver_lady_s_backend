package com.portfolio.silver_lady_s.pos.settings;

import com.portfolio.silver_lady_s.pos.customer.PosFieldRule;

import java.math.BigDecimal;
import java.util.List;

/**
 * Kassaning umumiy biznes sozlamalari (ikkala kompyuterga bir xil). Printer sozlamalari bu yerda EMAS — har kompyuterda o'ziniki.
 * Yangi qiymatlar faqat keyingi sotuvlarga ta'sir qiladi: sotuvda foiz/qoidalar nusxasi saqlanadi.
 */
public record PosSettings(Sales sales, Cashback cashback, Returns returns, Shifts shifts, Shop shop,
                          List<PosFieldRule> customerFields) {

    /** Bitta sotuvda bir nechta to'lov turi (standart: o'chiq) */
    public record Sales(boolean mixedPaymentsEnabled) {
    }

    /**
     * percent — berish foizi (0 — cashback berilmaydi, 2 xonagacha kasr: 2.5); spendEnabled — cashback bilan to'lash mumkinmi;
     * maxSpendPercent — chekning necha foizigacha; expiryDays — har bir cashback necha kun amal qiladi (0 — muddatsiz).
     */
    public record Cashback(BigDecimal percent, boolean spendEnabled, int maxSpendPercent, int expiryDays) {
    }

    /** Sabab majburiyligi va qaytarilgan tovar omborga qaytadimi (standart: hammasi yoqilgan) */
    public record Returns(boolean voidReasonRequired, boolean returnReasonRequired, boolean restockOnReturn) {
    }

    /**
     * Smena nazoratlari (har biri alohida). required — smena ochilmaguncha sotuv/qaytarish yo'q (standart: o'chiq); qolganlari
     * standart yoqilgan. showDifference o'chiq bo'lsa kassir pulni "ko'r-ko'rona" sanaydi.
     */
    public record Shifts(boolean required, boolean openingCashRequired, boolean closingCountRequired,
                         boolean showDifference, boolean closeReport) {
    }

    /** Chekdagi do'kon ma'lumoti */
    public record Shop(String shopName, String address, String phone, String footer, String website, String telegram) {
    }
}
