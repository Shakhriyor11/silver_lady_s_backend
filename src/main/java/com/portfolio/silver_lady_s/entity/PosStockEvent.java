package com.portfolio.silver_lady_s.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * Kassadan kelgan bitta ombor o'zgarishi. Id'ni kassa beradi (UUID), shuning uchun Persistable:
 * save() merge qilmasdan doim INSERT qiladi — parallel takroriy so'rov PK xatosiga uriladi,
 * mavjud yozuvni jimgina ustidan yozmaydi.
 */
@Entity
@Table(name = "pos_stock_events")
@Getter
@Setter
@NoArgsConstructor
public class PosStockEvent implements Persistable<UUID> {

    public enum Reason { SALE, RETURN, VOID }

    public enum Status { APPLIED, REJECTED }

    @Id
    @Column(name = "event_id")
    private UUID eventId;

    @Column(name = "device_user_id", nullable = false)
    private Long deviceUserId;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "size_entry_id")
    private Long sizeEntryId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Reason reason;

    @Column(name = "requested_delta", nullable = false)
    private int requestedDelta;

    @Column(name = "applied_delta", nullable = false)
    private int appliedDelta;

    /** Saytda yetmagan miqdor (qoldiq 0 dan pastga tushirilmadi) — admin hal qilishi kerak */
    @Column(nullable = false)
    private int shortfall;

    @Column(name = "resulting_quantity")
    private Integer resultingQuantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    @Column(length = 255)
    private String message;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Transient
    private boolean isNew = true;

    @Override
    public UUID getId() {
        return eventId;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        isNew = false;
    }
}
