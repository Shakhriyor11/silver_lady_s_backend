package com.portfolio.silver_lady_s.pos.auth;

import com.portfolio.silver_lady_s.exception.UnauthorizedException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * So'rov egasini BAZADAN qayta tekshiradi. Access token 30 daqiqagacha amal qiladi, shu vaqt ichida xodim faolsizlantirilgan
 * yoki roli o'zgargan bo'lishi mumkin — token'dagi rolga ishonib bo'lmaydi (kassa dasturidagi {@code currentUser} qoidasi bilan bir xil).
 */
@Component
@RequiredArgsConstructor
public class PosActors {

    private final PosUserRepository users;

    /** Faol xodim; bo'lmasa 401 (klient qayta kirishi kerak) */
    public PosUser active(long userId) {
        return users.findById(userId).filter(PosUser::active)
                .orElseThrow(() -> new UnauthorizedException("Akkaunt faol emas"));
    }

    /** Faol super-admin; kassir bo'lsa 403 */
    public PosUser admin(long userId) {
        PosUser user = active(userId);
        if (user.role() != PosRole.SUPER_ADMIN) {
            throw new AccessDeniedException("Bu amal faqat super-admin uchun");
        }
        return user;
    }
}
