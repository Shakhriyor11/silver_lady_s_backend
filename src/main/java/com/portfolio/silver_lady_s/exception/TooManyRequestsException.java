package com.portfolio.silver_lady_s.exception;

/** Juda ko'p urinish (masalan, parol xatolari tufayli akkaunt vaqtincha bloklangan) → 429 */
public class TooManyRequestsException extends RuntimeException {
    public TooManyRequestsException(String message) {
        super(message);
    }
}
