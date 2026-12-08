package com.emailfilter.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AuthRateLimiterTest {

    private final AuthRateLimiter limiter = new AuthRateLimiter();

    @Test
    void allowsUpToMaxThenBlocks() {
        assertTrue(limiter.allow("ip", 2, 60_000));
        assertTrue(limiter.allow("ip", 2, 60_000));
        assertFalse(limiter.allow("ip", 2, 60_000));
    }

    @Test
    void keysAreIndependent() {
        assertTrue(limiter.allow("a", 1, 60_000));
        assertTrue(limiter.allow("b", 1, 60_000));
        assertFalse(limiter.allow("a", 1, 60_000));
    }

    @Test
    void windowExpiryResetsCounter() {
        assertTrue(limiter.allow("ip", 1, 0));
        assertTrue(limiter.allow("ip", 1, 0));
    }
}
