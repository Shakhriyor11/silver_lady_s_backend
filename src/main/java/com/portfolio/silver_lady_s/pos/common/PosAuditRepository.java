package com.portfolio.silver_lady_s.pos.common;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** pos_audit_log: faqat qo'shiladi (jadvalda o'zgartirish/o'chirish triggerlar bilan taqiqlangan). Vaqt — server soati. */
@Repository
@RequiredArgsConstructor
public class PosAuditRepository {

    private final JdbcClient jdbc;

    public void log(Long userId, String action, String entity, Long entityId, String details) {
        jdbc.sql("""
                        INSERT INTO pos_audit_log (user_id, action, entity, entity_id, details)
                        VALUES (:userId, :action, :entity, :entityId, :details)""")
                .param("userId", userId)
                .param("action", action)
                .param("entity", entity)
                .param("entityId", entityId)
                .param("details", details)
                .update();
    }

    public record Entry(long id, Long userId, String username, String action, String entity, Long entityId, String details, java.time.Instant createdAt) {
    }

    /** Eng yangilari birinchi. beforeId — shu id'dan eskilarini olish (keyingi sahifa); action/userId — ixtiyoriy filtr */
    public java.util.List<Entry> recent(int limit, Long beforeId, String action, Long userId) {
        StringBuilder sql = new StringBuilder("""
                SELECT a.id, a.user_id, u.username, a.action, a.entity, a.entity_id, a.details, a.created_at
                FROM pos_audit_log a LEFT JOIN pos_users u ON u.id = a.user_id WHERE TRUE""");
        if (beforeId != null) sql.append(" AND a.id < :before");
        if (action != null) sql.append(" AND a.action = :action");
        if (userId != null) sql.append(" AND a.user_id = :userId");
        sql.append(" ORDER BY a.id DESC LIMIT :limit");
        var q = jdbc.sql(sql.toString()).param("limit", limit);
        if (beforeId != null) q = q.param("before", beforeId);
        if (action != null) q = q.param("action", action);
        if (userId != null) q = q.param("userId", userId);
        return q.query((rs, i) -> new Entry(rs.getLong("id"), (Long) rs.getObject("user_id"), rs.getString("username"), rs.getString("action"),
                rs.getString("entity"), (Long) rs.getObject("entity_id"), rs.getString("details"), rs.getTimestamp("created_at").toInstant())).list();
    }
}
