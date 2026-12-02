package com.accsaber.backend.service.application;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.UnauthorizedException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.application.TokenRequest;
import com.accsaber.backend.model.dto.response.application.TokenResponse;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.application.ApplicationGrant;
import com.accsaber.backend.model.entity.application.ApplicationGrantId;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.model.entity.application.ApplicationSession;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.application.ApplicationGrantRepository;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.application.ApplicationSessionRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.player.DuplicateUserService;
import com.accsaber.backend.service.staff.JwtService;
import com.accsaber.backend.util.Tokens;

@Service
public class ApplicationTokenService {

    private static final String BASIC_PREFIX = "Basic ";

    private final ApplicationRepository applicationRepository;
    private final ApplicationGrantRepository grantRepository;
    private final ApplicationSessionRepository sessionRepository;
    private final UserRepository userRepository;
    private final DuplicateUserService duplicateUserService;
    private final JwtService jwtService;
    private final AuthorizationCodes codes;
    private final long refreshTokenTtl;

    ApplicationTokenService(ApplicationRepository applicationRepository, ApplicationGrantRepository grantRepository,
            ApplicationSessionRepository sessionRepository, UserRepository userRepository,
            DuplicateUserService duplicateUserService, JwtService jwtService, AuthorizationCodes codes,
            @Value("${accsaber.jwt.player-refresh-token-ttl}") long refreshTokenTtl) {
        this.applicationRepository = applicationRepository;
        this.grantRepository = grantRepository;
        this.sessionRepository = sessionRepository;
        this.userRepository = userRepository;
        this.duplicateUserService = duplicateUserService;
        this.jwtService = jwtService;
        this.codes = codes;
        this.refreshTokenTtl = refreshTokenTtl;
    }

    private record Client(UUID id, String secret) {
    }

    @Transactional
    public TokenResponse exchange(TokenRequest request, String authorization) {
        Application application = requireClient(clientOf(request, authorization));
        return switch (request.grantType()) {
            case "authorization_code" -> exchangeCode(application, request);
            case "refresh_token" -> refresh(application, request.refreshToken());
            case "client_credentials" -> clientCredentials(application);
            default -> throw new ValidationException("grant_type", "Unsupported grant type");
        };
    }

    private TokenResponse exchangeCode(Application application, TokenRequest request) {
        AuthorizationCodes.Pending pending = codes.consume(request.code());
        if (pending == null
                || !pending.applicationId().equals(application.getId())
                || !pending.redirectUri().equals(request.redirectUri())
                || !Tokens.matchesChallenge(request.codeVerifier(), pending.codeChallenge())) {
            throw new UnauthorizedException("Invalid authorization code");
        }
        User user = requireUser(pending.userId());
        ApplicationGrant grant = grantRepository.findById(new ApplicationGrantId(application.getId(), user.getId()))
                .orElseGet(() -> ApplicationGrant.builder().application(application).user(user).build());
        Set<ApplicationScope> scopes = EnumSet.copyOf(pending.scopes());
        scopes.addAll(grant.getScopes());
        grant.setScopes(scopes);
        grantRepository.saveAndFlush(grant);

        String refreshToken = Tokens.random();
        Instant now = Instant.now();
        sessionRepository.save(ApplicationSession.builder()
                .applicationId(application.getId())
                .userId(user.getId())
                .refreshTokenHash(Tokens.hash(refreshToken))
                .refreshTokenExpiresAt(now.plusSeconds(refreshTokenTtl))
                .lastUsedAt(now)
                .build());
        return tokens(application.getId(), user.getId(), scopes, refreshToken);
    }

    private TokenResponse refresh(Application application, String presented) {
        if (presented == null) {
            throw new ValidationException("refresh_token", "refresh_token is required");
        }
        Instant now = Instant.now();
        ApplicationSession session = sessionRepository.findByRefreshTokenHashForUpdate(Tokens.hash(presented))
                .filter(found -> found.getApplicationId().equals(application.getId()))
                .filter(found -> found.getRefreshTokenExpiresAt().isAfter(now))
                .orElseThrow(() -> new UnauthorizedException("Invalid refresh token"));
        requireUser(session.getUserId());
        ApplicationGrant grant = grantRepository
                .findById(new ApplicationGrantId(application.getId(), session.getUserId()))
                .orElseThrow(() -> new UnauthorizedException("Invalid refresh token"));

        String refreshToken = Tokens.random();
        session.setRefreshTokenHash(Tokens.hash(refreshToken));
        session.setRefreshTokenExpiresAt(now.plusSeconds(refreshTokenTtl));
        session.setLastUsedAt(now);
        return tokens(application.getId(), session.getUserId(), grant.getScopes(), refreshToken);
    }

    private TokenResponse clientCredentials(Application application) {
        if (!application.isConfidential()) {
            throw new UnauthorizedException("client_credentials needs an application with a secret");
        }
        Set<ApplicationScope> scopes = EnumSet.of(ApplicationScope.WEBHOOKS_MANAGE);
        scopes.addAll(application.getScopes());
        return tokens(application.getId(), null, scopes, null);
    }

    private TokenResponse tokens(UUID applicationId, Long userId, Set<ApplicationScope> scopes, String refreshToken) {
        return new TokenResponse(jwtService.generateApplicationAccessToken(userId, applicationId, scopes), "Bearer",
                jwtService.getApplicationAccessTokenTtl(), refreshToken, ApplicationScope.join(scopes));
    }

    private Application requireClient(Client client) {
        if (client.id() == null) {
            throw new ValidationException("client_id", "client_id is required");
        }
        Application application = applicationRepository.findByIdAndActiveTrue(client.id())
                .orElseThrow(() -> new UnauthorizedException("Unknown client"));
        if (application.isConfidential() && !Tokens.matches(client.secret(), application.getSecretHash())) {
            throw new UnauthorizedException("Invalid client secret");
        }
        return application;
    }

    private User requireUser(Long userId) {
        return userRepository.findByIdAndActiveTrue(duplicateUserService.resolvePrimaryUserId(userId))
                .filter(user -> !user.isBanned())
                .orElseThrow(() -> new UnauthorizedException("The account for this authorization is not available"));
    }

    private static Client clientOf(TokenRequest request, String authorization) {
        if (authorization == null || !authorization.startsWith(BASIC_PREFIX)) {
            return new Client(request.clientId(), request.clientSecret());
        }
        try {
            String[] pair = new String(Base64.getDecoder().decode(authorization.substring(BASIC_PREFIX.length())),
                    StandardCharsets.UTF_8).split(":", 2);
            return new Client(UUID.fromString(pair[0]), pair.length > 1 ? pair[1] : null);
        } catch (IllegalArgumentException e) {
            throw new UnauthorizedException("Invalid client credentials");
        }
    }
}
