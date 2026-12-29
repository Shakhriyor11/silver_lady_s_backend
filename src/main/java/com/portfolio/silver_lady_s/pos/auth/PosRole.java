package com.portfolio.silver_lady_s.pos.auth;

import com.portfolio.silver_lady_s.entity.UserRole;

/** pos_users.role. Qiymatlar kassaning lokal bazasidagi bilan bir xil (import o'zgartirishsiz ko'chiradi). */
public enum PosRole {
    SUPER_ADMIN(UserRole.POS_ADMIN),
    CASHIER(UserRole.POS_CASHIER);

    private final UserRole jwtRole;

    PosRole(UserRole jwtRole) {
        this.jwtRole = jwtRole;
    }

    /** Access token'dagi Spring Security roli */
    public UserRole jwtRole() {
        return jwtRole;
    }
}
