package com.portfolio.silver_lady_s.pos.auth;

import com.portfolio.silver_lady_s.exception.BadRequestException;
import com.portfolio.silver_lady_s.pos.common.PosAuditRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Yangi (bo'sh) bazada birinchi super-admin yaratish. Mavjud kassa ma'lumotini ko'chirishda kerak EMAS
 * (import foydalanuvchilarni o'zi olib keladi) — faqat noldan boshlash yoki lokal ishlab chiqish uchun.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PosBootstrapService {

    static final int MIN_PASSWORD_LENGTH = 8;

    private final PosUserRepository users;
    private final PosPasswordHasher hasher;
    private final PosAuditRepository audit;

    /** @return yaratildimi (pos_users bo'sh emas bo'lsa — hech narsa qilmaydi) */
    @Transactional
    public boolean createFirstSuperAdminIfEmpty(String username, String password, String fullName) {
        if (users.count() > 0) {
            log.info("POS bootstrap o'tkazib yuborildi: foydalanuvchilar allaqachon bor");
            return false;
        }
        if (username == null || username.isBlank() || password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new BadRequestException("POS bootstrap: login kerak, parol kamida " + MIN_PASSWORD_LENGTH + " belgi bo'lishi shart");
        }
        long id = users.create(username.trim(), hasher.hash(password),
                fullName == null || fullName.isBlank() ? username.trim() : fullName.trim(), PosRole.SUPER_ADMIN, 100, null);
        audit.log(id, "POS_BOOTSTRAP", "pos_user", id, "birinchi super-admin yaratildi");
        log.warn("POS bootstrap: birinchi super-admin '{}' yaratildi. app.pos.bootstrap.enabled ni false qiling", username.trim());
        return true;
    }

    /** {@code app.pos.bootstrap.enabled=true} bo'lsagina ishga tushadi (standart: o'chiq) */
    @Component
    @RequiredArgsConstructor
    @ConditionalOnProperty(name = "app.pos.bootstrap.enabled", havingValue = "true")
    static class Runner implements ApplicationRunner {
        private final PosBootstrapService bootstrap;
        @Value("${app.pos.bootstrap.username:}") private String username;
        @Value("${app.pos.bootstrap.password:}") private String password;
        @Value("${app.pos.bootstrap.full-name:}") private String fullName;

        @Override
        public void run(ApplicationArguments args) {
            bootstrap.createFirstSuperAdminIfEmpty(username, password, fullName);
        }
    }
}
