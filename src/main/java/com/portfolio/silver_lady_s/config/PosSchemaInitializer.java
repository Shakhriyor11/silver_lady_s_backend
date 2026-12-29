package com.portfolio.silver_lady_s.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Flyway O'CHIQ profillarda (test, local) POS jadvallarini yaratadi: {@code db/migration/V<n>__pos_*.sql} fayllarini
 * versiya tartibida bajaradi. Prod'da (Flyway yoqiq) bu sinf ishlamaydi — o'sha fayllarni Flyway o'zi qo'llaydi.
 * <p>
 * Shuning uchun har bir {@code __pos_} migratsiyasi IDEMPOTENT bo'lishi shart (IF NOT EXISTS, CREATE OR REPLACE …) —
 * local bazada jadvallar qolib ketadi, test esa har safar yangi bazada ishlaydi. Testlar shu tariqa prod'dagi
 * HAQIQIY SQL'ni tekshiradi. Hibernate (create-drop) sayt jadvallarini avval yaratadi; POS jadvallari ularga FK bermaydi.
 */
@Component
@Order(0)
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "false")
public class PosSchemaInitializer implements ApplicationRunner {

    private static final Pattern VERSION = Pattern.compile("^V(\\d+)__pos_.*\\.sql$");

    private final JdbcTemplate jdbc;

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath*:db/migration/V*__pos_*.sql");
        Arrays.stream(files)
                .filter(r -> r.getFilename() != null && VERSION.matcher(r.getFilename()).matches())
                .sorted(Comparator.comparingInt(PosSchemaInitializer::version))
                .forEach(this::apply);
    }

    private void apply(Resource file) {
        try {
            String sql = StreamUtils.copyToString(file.getInputStream(), StandardCharsets.UTF_8);
            // pgjdbc ko'p buyruqli matnni (dollar-quote ichidagi ';' ga ham tegmasdan) o'zi bo'ladi
            jdbc.execute(sql);
            log.info("POS sxemasi qo'llandi: {}", file.getFilename());
        } catch (IOException e) {
            throw new IllegalStateException("POS migratsiyasini o'qib bo'lmadi: " + file.getFilename(), e);
        }
    }

    private static int version(Resource file) {
        Matcher m = VERSION.matcher(file.getFilename());
        if (!m.matches()) throw new IllegalStateException("Noto'g'ri migratsiya nomi: " + file.getFilename());
        return Integer.parseInt(m.group(1));
    }
}
