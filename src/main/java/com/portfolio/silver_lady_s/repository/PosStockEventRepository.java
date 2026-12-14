package com.portfolio.silver_lady_s.repository;

import com.portfolio.silver_lady_s.entity.PosStockEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface PosStockEventRepository extends JpaRepository<PosStockEvent, UUID> {

    /** Admin hal qilishi kerak bo'lgan hodisalar: saytda yetmagan yoki rad etilgan */
    @Query("""
            SELECT e FROM PosStockEvent e
            WHERE e.shortfall > 0 OR e.status = com.portfolio.silver_lady_s.entity.PosStockEvent.Status.REJECTED
            ORDER BY e.receivedAt DESC
            """)
    List<PosStockEvent> findConflicts(Pageable pageable);
}
