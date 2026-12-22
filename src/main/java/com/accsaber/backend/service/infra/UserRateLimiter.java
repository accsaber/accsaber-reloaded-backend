package com.accsaber.backend.service.infra;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

public class UserRateLimiter {

    private final int maxPerWindow;
    private final Cache<Long, AtomicLong> cache;

    public UserRateLimiter(int maxPerWindow, Duration window) {
        this.maxPerWindow = maxPerWindow;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(window)
                .maximumSize(50_000)
                .build();
    }

    public boolean tryAcquire(Long userId) {
        return tryAcquire(userId, 1);
    }

    public boolean tryAcquire(Long userId, int amount) {
        if (userId == null) {
            return false;
        }
        return cache.get(userId, k -> new AtomicLong(0)).addAndGet(amount) <= maxPerWindow;
    }
}
