package com.portfolio.silver_lady_s.pos.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** /api/pos/auth so'rov va javob shakllari */
public final class PosAuthDtos {

    private PosAuthDtos() {
    }

    /**
     * @param deviceId   kompyuter identifikatori (dastur birinchi ishga tushganda o'zi yaratadi); bloklangan kompyuter kira olmaydi
     * @param deviceName odam o'qiydigan nom (masalan, "Kassa 1"); ixtiyoriy
     */
    public record LoginRequest(
            @NotBlank @Size(max = 64) String username,
            @NotBlank @Size(max = 100) String password,
            UUID deviceId,
            @Size(max = 100) String deviceName) {
    }

    public record RefreshRequest(@NotBlank @Size(max = 200) String refreshToken) {
    }

    public record UserDto(long id, String username, String fullName, PosRole role, int maxDiscountPercent) {
        static UserDto of(PosUser u) {
            return new UserDto(u.id(), u.username(), u.fullName(), u.role(), u.maxDiscountPercent());
        }
    }

    /** @param expiresInSeconds access token qancha soniya amal qiladi */
    public record TokenResponse(String accessToken, String refreshToken, long expiresInSeconds, UserDto user) {
    }
}
