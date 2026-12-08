package com.emailfilter.exception;

/** La cuenta existe pero no puede entrar (pendiente, rechazada o desactivada). */
public class AccountAccessException extends RuntimeException {
    public AccountAccessException(String message) {
        super(message);
    }
}
