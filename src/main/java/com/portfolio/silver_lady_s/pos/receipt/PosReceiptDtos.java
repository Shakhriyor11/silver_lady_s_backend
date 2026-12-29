package com.portfolio.silver_lady_s.pos.receipt;

import com.portfolio.silver_lady_s.pos.customer.PosGender;
import com.portfolio.silver_lady_s.pos.sale.PosSaleDtos.SaleResponse;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** Chek chop etish uchun ma'lumot va chop etish jurnali. Pul tiyinda; tannarx yo'q. */
public final class PosReceiptDtos {

    private PosReceiptDtos() {
    }

    /** Chekda ko'rsatilishi mumkin bo'lgan mijoz maydonlari; qaysilari ko'rsatilishini kassa sozlamadagi qoidadan oladi */
    public record CustomerView(String phone, String fullName, LocalDate birthDate, PosGender gender, String note) {
    }

    /**
     * @param sale        sotuvning to'liq nusxasi (qatorlar, chegirmalar, to'lovlar, cashback) — sotuv paytidagi qiymatlar, keyin o'zgarmaydi
     * @param cashierName sotuvni qilgan kassirning ismi
     * @param printed     shu chek oldin muvaffaqiyatli chop etilgan (keyingisi "NUSXA" bo'ladi)
     */
    public record ReceiptResponse(SaleResponse sale, String cashierName, CustomerView customer, boolean printed) {
    }

    public record PrintLogRequest(@NotNull Boolean copy, @NotBlank @Size(max = 200) String printer, @NotNull Boolean success,
                                  @Size(max = 2000) String error) {
    }
}
