package com.portfolio.silver_lady_s.pos.customer;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Mijoz. phone har doim normallashtirilgan (+998XXXXXXXXX); qolgan maydonlar null bo'lishi mumkin. */
public record PosCustomer(
        long id,
        UUID uuid,
        String phone,
        String fullName,
        LocalDate birthDate,
        PosGender gender,
        String note,
        Instant createdAt
) {
}
