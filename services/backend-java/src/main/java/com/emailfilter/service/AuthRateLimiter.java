package com.emailfilter.service;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Límite en memoria por clave (IP + endpoint). Una sola instancia, igual que el
 * state de OAuth y las WebSockets: el despliegue actual no escala horizontal.
 */
@Component
public class AuthRateLimiter {

    private static final int MAX_KEYS = 10_000;
    private final Map<String, Window> windows = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Window> eldest) {
            return size() > MAX_KEYS;
        }
    };

    public synchronized boolean allow(String key, int max, long windowMs) {
        long now = System.currentTimeMillis();
        var window = windows.get(key);
        if (window == null || now - window.start >= windowMs) {
            windows.put(key, new Window(now));
            return true;
        }
        if (window.count >= max) {
            return false;
        }
        window.count++;
        return true;
    }

    private static final class Window {
        final long start;
        int count = 1;

        Window(long start) {
            this.start = start;
        }
    }
}
