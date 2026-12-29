package com.portfolio.silver_lady_s.pos.customer;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.time.LocalDate;
import java.util.UUID;

public final class PosCustomerDtos {

    private PosCustomerDtos() {
    }

    /**
     * @param uuid ixtiyoriy: kassa o'zi yaratgan identifikator (oflayn yaratishda). Shu uuid bilan mijoz bor bo'lsa, qayta
     *             yaratilmaydi — mavjudi qaytariladi (takror yuborish xavfsiz). Tahrirlashda e'tiborga olinmaydi.
     */
    public record CustomerRequest(
            @NotBlank @Size(max = 40) String phone,
            @Size(max = 200) String fullName,
            LocalDate birthDate,
            PosGender gender,
            @Size(max = 1000) String note,
            UUID uuid) {
    }

    public record CustomerResponse(long id, UUID uuid, String phone, String fullName, LocalDate birthDate,
                                   PosGender gender, String note, Instant createdAt) {
        static CustomerResponse of(PosCustomer c) {
            return new CustomerResponse(c.id(), c.uuid(), c.phone(), c.fullName(), c.birthDate(), c.gender(), c.note(), c.createdAt());
        }
    }

    /**
     * Mijozning cashback ko'rinishi. balanceTiyin — hozirgi (muddati o'tmagan) balans; entries — oxirgi yozuvlar, yangisi birinchi.
     * amountTiyin: kirim musbat, chiqim manfiy; remainingTiyin — faqat kirim lotlari uchun.
     */
    public record CashbackResponse(long balanceTiyin, List<CashbackEntryResponse> entries) {
    }

    public record CashbackEntryResponse(long id, String type, long amountTiyin, String receiptNo, Instant expiresAt,
                                        Instant createdAt, Long remainingTiyin) {
    }
}
