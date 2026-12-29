package com.portfolio.silver_lady_s.entity;

public enum UserRole {
    USER,
    ADMIN,
    /** Do'kon kassasi (POS) qurilma akkaunti: faqat /api/pos/** */
    POS,
    /**
     * Kassa (POS) xodimlari. Faqat JWT'dagi rol: foydalanuvchi {@code pos_users} jadvalida, sayt {@code users}ida EMAS.
     * Sayt akkauntiga bu rollar berilmaydi.
     */
    POS_ADMIN,
    POS_CASHIER;

    /** pos_users xodimlari (token id'si sayt users.id emas) */
    public boolean isPosStaff() {
        return this == POS_ADMIN || this == POS_CASHIER;
    }
}
