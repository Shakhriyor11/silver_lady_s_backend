package com.portfolio.silver_lady_s.pos.domain;

/** To'lov turlari (Click/Payme/Paynet faqat qayd uchun — haqiqiy API integratsiyasi yo'q). Yangi tur: enum + migratsiya CHECK. */
public enum PaymentMethod {
    CASH("Naqd"),
    CARD("Plastik karta"),
    CLICK("Click"),
    PAYME("Payme"),
    PAYNET("Paynet");

    private final String label;

    PaymentMethod(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
