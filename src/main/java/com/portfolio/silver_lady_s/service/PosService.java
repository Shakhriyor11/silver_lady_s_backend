package com.portfolio.silver_lady_s.service;

import com.portfolio.silver_lady_s.dto.PageResponse;
import com.portfolio.silver_lady_s.dto.pos.PosCatalogItemDto;
import com.portfolio.silver_lady_s.dto.pos.PosLowStockItemDto;
import com.portfolio.silver_lady_s.dto.pos.PosStockConflictDto;
import com.portfolio.silver_lady_s.dto.pos.PosStockEventRequest;
import com.portfolio.silver_lady_s.dto.pos.PosStockEventResult;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

public interface PosService {

    PageResponse<PosCatalogItemDto> getCatalog(Pageable pageable);

    List<PosStockEventResult> processStockEvents(Long deviceUserId, List<PosStockEventRequest> events);

    PosStockEventResult getStockEvent(UUID eventId);

    List<PosLowStockItemDto> getLowStock();

    List<PosStockConflictDto> getConflicts(int limit);
}
