package com.accsaber.backend.security;

import java.time.Instant;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.application.ApplicationRevocations;
import com.accsaber.backend.service.player.DuplicateUserService;
import com.accsaber.backend.service.staff.JwtService;

import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class PlayerTokenResolver {

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final DuplicateUserService duplicateUserService;
    private final ApplicationRevocations revocations;

    public record Resolution(User user, HttpStatus rejection, String reason, BooleanSupplier live) {

        public Resolution(User user, HttpStatus rejection, String reason) {
            this(user, rejection, reason, null);
        }

        static Resolution rejected(HttpStatus rejection, String reason) {
            return new Resolution(null, rejection, reason);
        }

        public boolean accepted() {
            return user != null;
        }
    }

    public Resolution resolve(String token) {
        return resolve(token, null);
    }

    public Resolution resolve(String token, ApplicationScope scope) {
        if (token == null || token.isBlank()) {
            return Resolution.rejected(HttpStatus.BAD_REQUEST, "missing token");
        }
        try {
            JwtService.VerifiedToken verified = jwtService.verify(token);
            if (JwtService.TYPE_PLAYER.equals(verified.type())) {
                return player(duplicateUserService.resolvePrimaryUserId(verified.playerId()), null);
            }
            boolean application = scope != null && JwtService.TYPE_APPLICATION.equals(verified.type())
                    && verified.subject() != null && verified.issuedAt() != null;
            return application ? application(verified, scope)
                    : Resolution.rejected(HttpStatus.UNAUTHORIZED, "non-player token");
        } catch (JwtException | IllegalArgumentException e) {
            return Resolution.rejected(HttpStatus.UNAUTHORIZED, "invalid token (" + e.getMessage() + ")");
        }
    }

    private Resolution application(JwtService.VerifiedToken verified, ApplicationScope scope) {
        if (!ApplicationScope.parse(verified.scope()).contains(scope)) {
            return Resolution.rejected(HttpStatus.FORBIDDEN, "token lacks " + scope.wire());
        }
        Long userId = duplicateUserService.resolvePrimaryUserId(verified.playerId());
        BooleanSupplier live = liveCheck(verified.applicationId(), userId, verified.issuedAt());
        return live.getAsBoolean() ? player(userId, live)
                : Resolution.rejected(HttpStatus.UNAUTHORIZED, "revoked application token");
    }

    private Resolution player(Long userId, BooleanSupplier live) {
        return userRepository.findByIdAndActiveTrue(userId)
                .filter(user -> !user.isBanned())
                .map(user -> new Resolution(user, null, null, live))
                .orElseGet(() -> Resolution.rejected(HttpStatus.FORBIDDEN, "user " + userId + " inactive or banned"));
    }

    private BooleanSupplier liveCheck(UUID applicationId, Long userId, Instant issuedAt) {
        Instant expiresAt = issuedAt.plusSeconds(jwtService.getApplicationAccessTokenTtl());
        return () -> Instant.now().isBefore(expiresAt) && !revocations.isRevoked(applicationId, userId, issuedAt);
    }
}
