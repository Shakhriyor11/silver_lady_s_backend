package com.portfolio.silver_lady_s.pos.customer;

/** Mijoz kartasidagi sozlanadigan maydonlar (DB CHECK bilan mos) */
public enum PosCustomerField {
    PHONE("Telefon"),
    FULL_NAME("Ism-familiya"),
    BIRTH_DATE("Tug'ilgan sana"),
    GENDER("Jins"),
    NOTE("Izoh");

    private final String label;

    PosCustomerField(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
