package com.portfolio.silver_lady_s.pos.auth;

import java.time.Instant;

/**
 * @param locked  hozir (server soati bo'yicha) bloklangan: locked_until > now()
 */
public record PosUser(
        long id,
        String username,
        String passwordHash,
        String fullName,
        PosRole role,
        boolean active,
        int failedLoginCount,
        Instant lockedUntil,
        boolean locked,
        int maxDiscountPercent
) {
}
