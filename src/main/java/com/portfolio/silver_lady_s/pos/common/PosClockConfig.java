package com.portfolio.silver_lady_s.pos.common;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** POS vaqt manbai. Narx oynasi, cashback muddati va chek yili shu soat bo'yicha; testlarda almashtirish mumkin. */
@Configuration
public class PosClockConfig {

    @Bean
    public Clock posClock() {
        return Clock.systemUTC();
    }
}
