package com.portfolio.silver_lady_s.integration;

import com.portfolio.silver_lady_s.entity.Category;
import com.portfolio.silver_lady_s.entity.Product;
import com.portfolio.silver_lady_s.entity.ProductSizeEntry;
import com.portfolio.silver_lady_s.entity.User;
import com.portfolio.silver_lady_s.entity.UserRole;
import com.portfolio.silver_lady_s.repository.CategoryRepository;
import com.portfolio.silver_lady_s.repository.ProductRepository;
import com.portfolio.silver_lady_s.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PosControllerTest extends AbstractIntegrationTest {

    @Autowired private CategoryRepository categoryRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private JwtService jwtTokens;
    @Autowired private TransactionTemplate transactionTemplate;

    private Category category;
    private String posToken;

    @BeforeEach
    void setUp() {
        category = new Category();
        category.setName("Uzuklar");
        category = categoryRepository.save(category);

        User device = createUser("kassa-1@silverladys.uz", "Kassa1234!", UserRole.POS);
        posToken = jwtTokens.generateAccessToken(device);
    }

    // ── ruxsatlar ─────────────────────────────────────────────────────────────────

    @Test
    void catalog_requiresPosRole() throws Exception {
        mockMvc.perform(get("/api/pos/catalog")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/pos/catalog").header("Authorization", bearer(userToken())))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/pos/catalog").header("Authorization", bearer(adminToken())))
                .andExpect(status().isForbidden());
    }

    @Test
    void posRole_cannotUseAdminProductEndpoints() throws Exception {
        mockMvc.perform(post("/api/products").header("Authorization", bearer(posToken))
                        .contentType(APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void lowStockAndConflicts_visibleToAdminAndPos_notToUser() throws Exception {
        mockMvc.perform(get("/api/pos/low-stock").header("Authorization", bearer(adminToken())))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/pos/conflicts").header("Authorization", bearer(posToken)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/pos/low-stock").header("Authorization", bearer(userToken())))
                .andExpect(status().isForbidden());
    }

    // ── katalog ───────────────────────────────────────────────────────────────────

    @Test
    void catalog_containsCostSkuDiscountAndSizes() throws Exception {
        Product p = productWithSizes("Kumush uzuk", 3, 1);
        p.setCostPrice(new BigDecimal("90000.00"));
        p.setSku("SL-1");
        p.setDiscountPercent(10);
        productRepository.save(p);

        mockMvc.perform(get("/api/pos/catalog").header("Authorization", bearer(posToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].costPrice").value(90000.00))
                .andExpect(jsonPath("$.content[0].sku").value("SL-1"))
                .andExpect(jsonPath("$.content[0].discountPercent").value(10))
                .andExpect(jsonPath("$.content[0].stockQuantity").value(4))
                .andExpect(jsonPath("$.content[0].sizes.length()").value(2))
                .andExpect(jsonPath("$.content[0].categories[0]").value("Uzuklar"));
    }

    @Test
    void catalog_usesUzbekNamesAndFallsBackToBaseName() throws Exception {
        Product withUz = productWithSizes("Silver ring", 1, 1);
        withUz.setNameUz("Kumush uzuk");
        productRepository.save(withUz);
        Product withoutUz = simpleProduct("Zanjir", 5);
        withoutUz.setNameUz("  ");
        productRepository.save(withoutUz);

        String body = mockMvc.perform(get("/api/pos/catalog").header("Authorization", bearer(posToken)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        org.assertj.core.api.Assertions.assertThat(body)
                .contains("\"name\":\"Kumush uzuk\"")
                .contains("\"name\":\"Zanjir\"")
                .doesNotContain("Silver ring");
    }

    // ── ombor hodisalari ──────────────────────────────────────────────────────────

    @Test
    void sale_decrementsStock() throws Exception {
        Product p = simpleProduct("Bilaguzuk", 5);

        postEvents(event(UUID.randomUUID(), p.getId(), null, "SALE", -2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].outcome").value("APPLIED"))
                .andExpect(jsonPath("$[0].appliedDelta").value(-2))
                .andExpect(jsonPath("$[0].resultingQuantity").value(3))
                .andExpect(jsonPath("$[0].lowStock").value(false));

        assertThat(stockOf(p.getId())).isEqualTo(3);
    }

    @Test
    void sameEventSentTwice_decrementsOnlyOnce() throws Exception {
        Product p = simpleProduct("Bilaguzuk", 5);
        UUID id = UUID.randomUUID();

        postEvents(event(id, p.getId(), null, "SALE", -1))
                .andExpect(jsonPath("$[0].outcome").value("APPLIED"));
        postEvents(event(id, p.getId(), null, "SALE", -1))
                .andExpect(jsonPath("$[0].outcome").value("DUPLICATE"))
                .andExpect(jsonPath("$[0].resultingQuantity").value(4));

        assertThat(stockOf(p.getId())).isEqualTo(4);

        mockMvc.perform(get("/api/pos/stock-events/" + id).header("Authorization", bearer(posToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultingQuantity").value(4));
    }

    @Test
    void parallelDuplicates_decrementOnlyOnce() throws Exception {
        Product p = simpleProduct("Bilaguzuk", 10);
        String body = event(UUID.randomUUID(), p.getId(), null, "SALE", -1);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            Callable<Integer> call = () -> mockMvc.perform(post("/api/pos/stock-events")
                            .header("Authorization", bearer(posToken))
                            .contentType(APPLICATION_JSON).content(body))
                    .andReturn().getResponse().getStatus();
            var futures = pool.invokeAll(java.util.Collections.nCopies(4, call));
            for (Future<Integer> f : futures) assertThat(f.get()).isEqualTo(200);
        } finally {
            pool.shutdown();
        }

        assertThat(stockOf(p.getId())).isEqualTo(9);
    }

    @Test
    void sameEventIdWithDifferentPayload_isRejected() throws Exception {
        Product p = simpleProduct("Bilaguzuk", 5);
        UUID id = UUID.randomUUID();
        postEvents(event(id, p.getId(), null, "SALE", -1));

        postEvents(event(id, p.getId(), null, "SALE", -3))
                .andExpect(jsonPath("$[0].outcome").value("REJECTED"));
        assertThat(stockOf(p.getId())).isEqualTo(4);
    }

    @Test
    void insufficientStock_neverGoesNegative_andIsReportedAsConflict() throws Exception {
        Product p = simpleProduct("Oxirgi uzuk", 1);

        postEvents(event(UUID.randomUUID(), p.getId(), null, "SALE", -3))
                .andExpect(jsonPath("$[0].outcome").value("APPLIED"))
                .andExpect(jsonPath("$[0].appliedDelta").value(-1))
                .andExpect(jsonPath("$[0].shortfall").value(2))
                .andExpect(jsonPath("$[0].resultingQuantity").value(0));

        assertThat(stockOf(p.getId())).isZero();

        mockMvc.perform(get("/api/pos/conflicts").header("Authorization", bearer(adminToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].productId").value(p.getId()))
                .andExpect(jsonPath("$[0].shortfall").value(2));
    }

    @Test
    void lowStock_flaggedAtTwoOrLess_andListedForAdmin() throws Exception {
        Product many = simpleProduct("Kop qolgan", 10);
        Product few = simpleProduct("Kam qolgan", 3);
        productWithSizes("Olchamli", 5, 2);

        postEvents(event(UUID.randomUUID(), few.getId(), null, "SALE", -1))
                .andExpect(jsonPath("$[0].resultingQuantity").value(2))
                .andExpect(jsonPath("$[0].lowStock").value(true));

        mockMvc.perform(get("/api/pos/low-stock").header("Authorization", bearer(adminToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].quantity").value(2))
                .andExpect(jsonPath("$[?(@.name == 'Kop qolgan')]").isEmpty())
                .andExpect(jsonPath("$[?(@.name == 'Olchamli')].size").value("17"));
        assertThat(many.getId()).isNotNull();
    }

    @Test
    void sizedProduct_decrementsSizeAndTotal_andRequiresSize() throws Exception {
        Product p = productWithSizes("Uzuk", 3, 1);
        Long size16 = p.getSizeEntries().get(0).getId();

        postEvents(event(UUID.randomUUID(), p.getId(), null, "SALE", -1))
                .andExpect(jsonPath("$[0].outcome").value("REJECTED"));

        postEvents(event(UUID.randomUUID(), p.getId(), size16, "SALE", -2))
                .andExpect(jsonPath("$[0].outcome").value("APPLIED"))
                .andExpect(jsonPath("$[0].resultingQuantity").value(1));

        assertThat(stockOf(p.getId())).isEqualTo(2);
        assertThat(sizeQuantity(size16)).isEqualTo(1);
    }

    @Test
    void sizeOfAnotherProduct_isRejected() throws Exception {
        Product a = productWithSizes("Uzuk A", 3, 1);
        Product b = productWithSizes("Uzuk B", 3, 1);

        postEvents(event(UUID.randomUUID(), a.getId(), b.getSizeEntries().get(0).getId(), "SALE", -1))
                .andExpect(jsonPath("$[0].outcome").value("REJECTED"));
        assertThat(stockOf(a.getId())).isEqualTo(4);
        assertThat(stockOf(b.getId())).isEqualTo(4);
    }

    @Test
    void return_incrementsStock() throws Exception {
        Product p = simpleProduct("Bilaguzuk", 0);

        postEvents(event(UUID.randomUUID(), p.getId(), null, "RETURN", 1))
                .andExpect(jsonPath("$[0].resultingQuantity").value(1));
        assertThat(stockOf(p.getId())).isEqualTo(1);
    }

    @Test
    void oneBadEventInBatch_doesNotBlockOthers() throws Exception {
        Product p = simpleProduct("Bilaguzuk", 5);
        String batch = "{\"events\":[" + item(UUID.randomUUID(), 999_999L, null, "SALE", -1) + ","
                + item(UUID.randomUUID(), p.getId(), null, "SALE", -1) + "]}";

        mockMvc.perform(post("/api/pos/stock-events").header("Authorization", bearer(posToken))
                        .contentType(APPLICATION_JSON).content(batch))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].outcome").value("REJECTED"))
                .andExpect(jsonPath("$[1].outcome").value("APPLIED"));
        assertThat(stockOf(p.getId())).isEqualTo(4);
    }

    @Test
    void wrongDeltaSign_returns400() throws Exception {
        Product p = simpleProduct("Bilaguzuk", 5);
        postEvents(event(UUID.randomUUID(), p.getId(), null, "SALE", 1))
                .andExpect(status().isBadRequest());
        assertThat(stockOf(p.getId())).isEqualTo(5);
    }

    // ── helpers ───────────────────────────────────────────────────────────────────

    private org.springframework.test.web.servlet.ResultActions postEvents(String body) throws Exception {
        return mockMvc.perform(post("/api/pos/stock-events")
                .header("Authorization", bearer(posToken))
                .contentType(APPLICATION_JSON)
                .content(body));
    }

    private static String event(UUID id, Long productId, Long sizeEntryId, String reason, int delta) {
        return "{\"events\":[" + item(id, productId, sizeEntryId, reason, delta) + "]}";
    }

    private static String item(UUID id, Long productId, Long sizeEntryId, String reason, int delta) {
        return """
                {"eventId":"%s","productId":%d,"sizeEntryId":%s,"reason":"%s","delta":%d,"occurredAt":"2026-10-29T10:00:00Z"}
                """.formatted(id, productId, sizeEntryId == null ? "null" : sizeEntryId.toString(), reason, delta);
    }

    private Product simpleProduct(String name, int stock) {
        Product p = new Product();
        p.setName(name);
        p.setPrice(new BigDecimal("100000.00"));
        p.setStockQuantity(stock);
        p.getCategories().add(category);
        return productRepository.save(p);
    }

    /** Ikki o'lcham: "16" (q16 dona) va "17" (q17 dona) */
    private Product productWithSizes(String name, int q16, int q17) {
        Product p = new Product();
        p.setName(name);
        p.setPrice(new BigDecimal("100000.00"));
        p.getCategories().add(category);
        p.getSizeEntries().add(ProductSizeEntry.builder().product(p).size("16").quantity(q16).sortOrder(0).build());
        p.getSizeEntries().add(ProductSizeEntry.builder().product(p).size("17").quantity(q17).sortOrder(1).build());
        p.setStockQuantity(q16 + q17);
        return productRepository.save(p);
    }

    private int stockOf(Long productId) {
        return transactionTemplate.execute(s -> productRepository.findById(productId).orElseThrow().getStockQuantity());
    }

    private int sizeQuantity(Long sizeEntryId) {
        return transactionTemplate.execute(s -> productRepository.findAll().stream()
                .flatMap(p -> p.getSizeEntries().stream())
                .filter(e -> e.getId().equals(sizeEntryId))
                .findFirst().orElseThrow().getQuantity());
    }

    @Test
    void posAccount_logsInWithPassword_readsCatalog_butNotAdminEndpoints() throws Exception {
        createUser("kassa-login@test.com", "Kassa1234!", com.portfolio.silver_lady_s.entity.UserRole.POS);
        String token = loginToken("kassa-login@test.com", "Kassa1234!");

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/pos/catalog")
                        .header("Authorization", bearer(token)))
                .andExpect(status().isOk());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/users")
                        .header("Authorization", bearer(token)))
                .andExpect(status().isForbidden());
    }
}
