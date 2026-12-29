package com.portfolio.silver_lady_s.pos.auth;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Muddati o'tgan va bekor qilinganiga bir haftadan oshgan POS refresh tokenlarni kechasi o'chiradi */
@Component
@RequiredArgsConstructor
@Slf4j
public class PosTokenCleanupScheduler {

    private final PosRefreshTokenRepository tokens;

    @Scheduled(cron = "0 15 2 * * *", zone = "UTC")
    public void cleanup() {
        log.info("POS token cleanup: {} ta eski refresh token o'chirildi", tokens.deleteExpiredAndRevoked());
    }
}
