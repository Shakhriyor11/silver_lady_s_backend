package com.portfolio.silver_lady_s.dto.pos;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record PosStockEventBatchRequest(
        @NotEmpty @Size(max = 100) List<@Valid PosStockEventRequest> events
) {
}
