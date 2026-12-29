package com.portfolio.silver_lady_s.pos.settings;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.Map;

/** pos_settings: oddiy kalit-qiymat. Kalit nomlari kassaning lokal app_settings jadvalidagi bilan bir xil (import o'zgartirmaydi). */
@Repository
@RequiredArgsConstructor
public class PosSettingsRepository {

    private final JdbcClient jdbc;

    public Map<String, String> all() {
        Map<String, String> map = new HashMap<>();
        jdbc.sql("SELECT key, value FROM pos_settings").query((rs, i) -> {
            map.put(rs.getString("key"), rs.getString("value"));
            return null;
        }).list();
        return map;
    }

    public void put(String key, String value, long userId) {
        jdbc.sql("""
                        INSERT INTO pos_settings (key, value, updated_by) VALUES (:key, :value, :userId)
                        ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = now(), updated_by = EXCLUDED.updated_by""")
                .param("key", key).param("value", value).param("userId", userId).update();
    }
}
