package com.portfolio.silver_lady_s.pos.domain;


/** Kassir beradigan chek chegirmasi: butun foiz yoki summa. Sayt chegirmasidan keyingi summaga qo'llanadi. */
public record ManualDiscount(Type type, int percent, Money amount) {

    public enum Type { NONE, PERCENT, AMOUNT }

    public static ManualDiscount none() {
        return new ManualDiscount(Type.NONE, 0, Money.ZERO);
    }

    public static ManualDiscount percent(int percent) {
        return new ManualDiscount(Type.PERCENT, percent, Money.ZERO);
    }

    public static ManualDiscount amount(Money amount) {
        return new ManualDiscount(Type.AMOUNT, 0, amount);
    }

    /** sales.manual_discount_value ga yoziladigan qiymat (tarix uchun: kassir aynan nima kiritgan) */
    public String storedValue() {
        return switch (type) {
            case NONE -> null;
            case PERCENT -> String.valueOf(percent);
            case AMOUNT -> amount.toString();
        };
    }
}
