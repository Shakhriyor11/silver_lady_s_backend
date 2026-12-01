package com.portfolio.silver_lady_s.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SiteSettingsControllerTest extends AbstractIntegrationTest {

    private String admin;

    @BeforeEach
    void setUp() throws Exception {
        // site_settings testlar orasida tozalanmaydi — API orqali boshlang'ich holatga qaytaramiz (kesh ham tozalanadi)
        admin = adminToken();
        update("{\"leavesEffectEnabled\":false,\"snowEffectEnabled\":false}");
    }

    @Test
    void update_enableSnow_publicGetReturnsFreshValue() throws Exception {
        // Avval o'qib keshni to'ldiramiz
        mockMvc.perform(get("/api/site-settings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snowEffectEnabled").value(false));

        update("{\"snowEffectEnabled\":true}");

        mockMvc.perform(get("/api/site-settings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snowEffectEnabled").value(true))
                .andExpect(jsonPath("$.leavesEffectEnabled").value(false));
    }

    @Test
    void update_onlyLeaves_keepsSnowValue() throws Exception {
        update("{\"snowEffectEnabled\":true}");
        update("{\"leavesEffectEnabled\":true}");

        mockMvc.perform(get("/api/site-settings"))
                .andExpect(jsonPath("$.snowEffectEnabled").value(true))
                .andExpect(jsonPath("$.leavesEffectEnabled").value(true));
    }

    @Test
    void update_asUser_returns403() throws Exception {
        mockMvc.perform(put("/api/site-settings")
                        .header("Authorization", bearer(userToken()))
                        .contentType(APPLICATION_JSON)
                        .content("{\"snowEffectEnabled\":true}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/site-settings"))
                .andExpect(jsonPath("$.snowEffectEnabled").value(false));
    }

    private void update(String json) throws Exception {
        mockMvc.perform(put("/api/site-settings")
                        .header("Authorization", bearer(admin))
                        .contentType(APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk());
    }
}
