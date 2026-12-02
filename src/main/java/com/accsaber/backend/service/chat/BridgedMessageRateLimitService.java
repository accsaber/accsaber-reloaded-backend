package com.accsaber.backend.service.chat;

import java.time.Duration;

import org.springframework.stereotype.Service;

import com.accsaber.backend.service.infra.UserRateLimiter;

@Service
public class BridgedMessageRateLimitService extends UserRateLimiter {

    public BridgedMessageRateLimitService() {
        super(3, Duration.ofSeconds(1));
    }
}
