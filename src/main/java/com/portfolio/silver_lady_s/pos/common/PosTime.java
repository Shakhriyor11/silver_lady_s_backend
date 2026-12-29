package com.portfolio.silver_lady_s.pos.common;

import java.time.ZoneId;

/** Do'kon vaqt zonasi: kun chegarasi (bekor qilish "o'sha kuni", hisobotlar, chek yili) shu zona bo'yicha */
public final class PosTime {
    public static final ZoneId SHOP_ZONE = ZoneId.of("Asia/Tashkent");

    private PosTime() {
    }
}
