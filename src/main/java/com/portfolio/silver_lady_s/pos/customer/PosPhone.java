package com.portfolio.silver_lady_s.pos.customer;

import com.portfolio.silver_lady_s.exception.BadRequestException;

/**
 * O'zbekiston telefon raqamini +998XXXXXXXXX (E.164) ko'rinishiga keltiradi (kassa dasturidagi PhoneNumber bilan bir xil).
 * Qabul qilinadi: "+998 90 123 45 67", "998901234567", "901234567", "(90) 123-45-67".
 */
public final class PosPhone {

    private static final String COUNTRY_CODE = "998";
    private static final int NATIONAL_LENGTH = 9;

    private PosPhone() {
    }

    public static String normalize(String raw) {
        String digits = digitsOf(raw);
        if (digits.length() == COUNTRY_CODE.length() + NATIONAL_LENGTH && digits.startsWith(COUNTRY_CODE)) {
            digits = digits.substring(COUNTRY_CODE.length());
        }
        if (digits.length() != NATIONAL_LENGTH) {
            throw new BadRequestException("Telefon raqami noto'g'ri. Namuna: +998 90 123 45 67");
        }
        return "+" + COUNTRY_CODE + digits;
    }

    public static String digitsOf(String raw) {
        return raw == null ? "" : raw.replaceAll("\\D", "");
    }
}
