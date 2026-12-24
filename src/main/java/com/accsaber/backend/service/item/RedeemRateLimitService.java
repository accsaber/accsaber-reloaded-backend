package com.accsaber.backend.service.item;

import java.time.Duration;

import org.springframework.stereotype.Service;

import com.accsaber.backend.service.infra.UserRateLimiter;

@Service
public class RedeemRateLimitService extends UserRateLimiter {

    public RedeemRateLimitService() {
        super(10, Duration.ofMinutes(10));
    }
}
