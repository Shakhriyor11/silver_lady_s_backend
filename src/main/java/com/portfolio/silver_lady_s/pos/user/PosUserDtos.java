package com.portfolio.silver_lady_s.pos.user;

import com.portfolio.silver_lady_s.pos.auth.PosRole;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class PosUserDtos {

    private PosUserDtos() {
    }

    public record UserView(long id, String username, String fullName, PosRole role, boolean active, int maxDiscountPercent, boolean locked) {
    }

    public record CreateUserRequest(@NotNull @Size(max = 64) String username, @NotNull @Size(max = 200) String fullName,
                                    @NotNull @Size(max = 200) String password, @Min(0) @Max(100) Integer maxDiscountPercent) {
    }

    /** Berilmagan maydon o'zgarmaydi */
    public record UpdateUserRequest(@Size(max = 200) String fullName, @Min(0) @Max(100) Integer maxDiscountPercent, Boolean active) {
    }

    public record ResetPasswordRequest(@NotNull @Size(max = 200) String newPassword) {
    }

    public record ChangePasswordRequest(@NotNull @Size(max = 200) String currentPassword, @NotNull @Size(max = 200) String newPassword) {
    }
}
