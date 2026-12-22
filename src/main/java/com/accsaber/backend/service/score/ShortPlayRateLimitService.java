package com.accsaber.backend.service.score;

import java.time.Duration;

import org.springframework.stereotype.Service;

import com.accsaber.backend.service.infra.UserRateLimiter;

@Service
public class ShortPlayRateLimitService extends UserRateLimiter {

    public ShortPlayRateLimitService() {
        super(60, Duration.ofMinutes(10));
    }
}
