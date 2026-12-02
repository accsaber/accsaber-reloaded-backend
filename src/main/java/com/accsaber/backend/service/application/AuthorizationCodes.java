package com.accsaber.backend.service.application;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.util.Tokens;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

@Component
class AuthorizationCodes {

    record Pending(UUID applicationId, Long userId, Set<ApplicationScope> scopes, String redirectUri,
            String codeChallenge) {
    }

    private final Cache<String, Pending> pending = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(5))
            .maximumSize(10_000)
            .build();

    String issue(Pending authorization) {
        String code = Tokens.random();
        pending.put(code, authorization);
        return code;
    }

    Pending consume(String code) {
        return code == null ? null : pending.asMap().remove(code);
    }
}
