package com.portfolio.silver_lady_s.pos.common;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Mashina o'qiy oladigan xato kodi (PRICE_CHANGED, INSUFFICIENT_STOCK, …) va qo'shimcha ma'lumot bilan javob.
 * Kassa dasturi {@code code} bo'yicha harakat qiladi (masalan, narx o'zgarganda yangi hisobni ko'rsatadi).
 */
public class PosApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Map<String, Object> extra;

    public PosApiException(HttpStatus status, String code, String message, Map<String, Object> extra) {
        super(message);
        this.status = status;
        this.code = code;
        this.extra = extra == null ? Map.of() : extra;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
    public Map<String, Object> extra() { return extra; }
}
