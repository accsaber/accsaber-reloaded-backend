package com.accsaber.backend.service.application;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.accsaber.backend.service.staff.JwtService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

@Component
public class ApplicationRevocations {

    private final Cache<String, Instant> revokedAt;

    public ApplicationRevocations(JwtService jwtService) {
        this.revokedAt = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(jwtService.getApplicationAccessTokenTtl()))
                .build();
    }

    public void revoke(UUID applicationId, Long userId) {
        revokedAt.put(grantKey(applicationId, userId), Instant.now());
    }

    public void revokeApplication(UUID applicationId) {
        revokedAt.put(applicationId.toString(), Instant.now());
    }

    public boolean isRevoked(UUID applicationId, Long userId, Instant issuedAt) {
        return revokedSince(applicationId.toString(), issuedAt)
                || revokedSince(grantKey(applicationId, userId), issuedAt);
    }

    private boolean revokedSince(String key, Instant issuedAt) {
        Instant revoked = revokedAt.getIfPresent(key);
        return revoked != null && (issuedAt == null || !issuedAt.isAfter(revoked));
    }

    private static String grantKey(UUID applicationId, Long userId) {
        return applicationId + ":" + userId;
    }
}
