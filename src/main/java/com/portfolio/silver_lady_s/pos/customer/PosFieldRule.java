package com.portfolio.silver_lady_s.pos.customer;

import jakarta.validation.constraints.NotNull;

public record PosFieldRule(@NotNull PosCustomerField field, boolean required, boolean showOnReceipt) {
}
