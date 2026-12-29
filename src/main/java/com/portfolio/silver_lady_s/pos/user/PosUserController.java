package com.portfolio.silver_lady_s.pos.user;

import com.portfolio.silver_lady_s.pos.common.PosAuditRepository;
import com.portfolio.silver_lady_s.pos.auth.PosActors;
import com.portfolio.silver_lady_s.pos.user.PosUserDtos.*;
import com.portfolio.silver_lady_s.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Xodimlar: ro'yxat/yaratish/tahrirlash/parolni tiklash — POS_ADMIN (SecurityConfig + servisda bazadan qayta tekshiriladi);
 * o'z parolini almashtirish — ikkala rol. Audit jurnali — POS_ADMIN.
 */
@RestController
@RequestMapping("/api/pos")
@RequiredArgsConstructor
public class PosUserController {

    private final PosUserService service;
    private final PosActors actors;
    private final PosAuditRepository audit;

    private static long actor() {
        return CurrentUser.principal().getUserId();
    }

    @GetMapping("/users")
    public List<UserView> list() {
        return service.list(actor());
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    public UserView create(@Valid @RequestBody CreateUserRequest req) {
        return service.create(actor(), req);
    }

    @PatchMapping("/users/{id}")
    public UserView update(@PathVariable long id, @Valid @RequestBody UpdateUserRequest req) {
        return service.update(actor(), id, req);
    }

    @PutMapping("/users/{id}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@PathVariable long id, @Valid @RequestBody ResetPasswordRequest req) {
        service.resetPassword(actor(), id, req);
    }

    /** Joriy parol bilan; muvaffaqiyatda barcha kompyuterlardan chiqariladi (qayta kirish kerak) */
    @PutMapping("/users/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeOwnPassword(@Valid @RequestBody ChangePasswordRequest req) {
        service.changeOwnPassword(actor(), req);
    }

    /** Audit jurnali, yangilari birinchi; keyingi sahifa uchun {@code beforeId} */
    @GetMapping("/audit")
    public List<PosAuditRepository.Entry> audit(@RequestParam(defaultValue = "100") int limit, @RequestParam(required = false) Long beforeId,
                                                @RequestParam(required = false) String action, @RequestParam(required = false) Long userId) {
        actors.admin(actor());
        return audit.recent(Math.max(1, Math.min(limit, 500)), beforeId, action, userId);
    }
}
