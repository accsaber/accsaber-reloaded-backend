package com.accsaber.backend.service.score;

import java.time.Duration;

import org.springframework.stereotype.Service;

import com.accsaber.backend.service.infra.UserRateLimiter;

@Service
public class ReplayRateLimitService extends UserRateLimiter {

    public ReplayRateLimitService() {
        super(200 * 1024 * 1024, Duration.ofDays(1));
    }
}
