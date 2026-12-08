package com.emailfilter.exception;

/** La operación choca con el estado actual del recurso. */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
