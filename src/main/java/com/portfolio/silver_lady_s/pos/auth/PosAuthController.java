package com.portfolio.silver_lady_s.pos.auth;

import com.portfolio.silver_lady_s.pos.auth.PosAuthDtos.LoginRequest;
import com.portfolio.silver_lady_s.pos.auth.PosAuthDtos.RefreshRequest;
import com.portfolio.silver_lady_s.pos.auth.PosAuthDtos.TokenResponse;
import com.portfolio.silver_lady_s.pos.auth.PosAuthDtos.UserDto;
import com.portfolio.silver_lady_s.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/**
 * Kassa xodimlari uchun kirish. Ruxsatlar SecurityConfig'da: login/refresh/logout ochiq,
 * logout-all va me — faqat POS_ADMIN/POS_CASHIER tokeni bilan.
 */
@RestController
@RequestMapping("/api/pos/auth")
@RequiredArgsConstructor
public class PosAuthController {

    private final PosAuthService auth;

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest req, HttpServletRequest http) {
        return auth.login(req, clientIp(http));
    }

    @PostMapping("/refresh")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest req) {
        return auth.refresh(req.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshRequest req) {
        auth.logout(req.refreshToken());
    }

    @PostMapping("/logout-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logoutAll() {
        auth.logoutAll(CurrentUser.principal().getUserId());
    }

    /** Joriy foydalanuvchi (bazadan yangi o'qiladi: rol yoki chegirma limiti o'zgargan bo'lishi mumkin) */
    @GetMapping("/me")
    public UserDto me() {
        return auth.me(CurrentUser.principal().getUserId());
    }

    /** Nginx o'rnatgan X-Real-IP (RateLimitFilter bilan bir xil qoida; X-Forwarded-For soxtalashtiriladi) */
    private static String clientIp(HttpServletRequest request) {
        String real = request.getHeader("X-Real-IP");
        return real != null && !real.isBlank() ? real.trim() : request.getRemoteAddr();
    }
}
