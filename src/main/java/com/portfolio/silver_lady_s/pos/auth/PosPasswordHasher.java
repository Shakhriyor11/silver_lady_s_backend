package com.portfolio.silver_lady_s.pos.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Kassa parollari: BCrypt, cost 12 (kassaning lokal bazasidagi bilan bir xil; xeshlar import qilinadi).
 * Sayt {@code PasswordEncoder} bean'i (cost 10) bilan adashmaslik uchun alohida sinf — bean sifatida ro'yxatdan o'tkazilmaydi.
 */
@Component
public class PosPasswordHasher {

    private final BCryptPasswordEncoder encoder;
    /** Mavjud bo'lmagan login uchun ham xesh tekshiriladi — javob vaqti bo'yicha foydalanuvchi borligi bilinmasin */
    private final String dummyHash;

    public PosPasswordHasher(@Value("${app.pos.bcrypt-cost:12}") int cost) {
        this.encoder = new BCryptPasswordEncoder(cost);
        byte[] random = new byte[16];
        new SecureRandom().nextBytes(random);
        this.dummyHash = encoder.encode(HexFormat.of().formatHex(random));
    }

    public String hash(String password) {
        return encoder.encode(password);
    }

    /** Noto'g'ri formatdagi xesh yoki 72 baytdan uzun parol istisno emas, oddiy "mos kelmadi" */
    public boolean matches(String password, String hash) {
        try {
            return encoder.matches(password, hash);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public void spendTimeLikeAMismatch(String password) {
        matches(password, dummyHash);
    }
}
