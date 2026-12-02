package com.accsaber.backend.service.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.accsaber.backend.exception.UnauthorizedException;
import com.accsaber.backend.model.dto.request.application.TokenRequest;
import com.accsaber.backend.model.dto.response.application.TokenResponse;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.application.ApplicationGrant;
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

class ApplicationTokenServiceTest {

    private static final String SECRET = Base64.getEncoder().encodeToString(new byte[32]);
    private static final UUID APP = UUID.randomUUID();
    private static final long USER = 7L;
    private static final String REDIRECT = "https://example.com/callback";
    private static final String VERIFIER = "v".repeat(43);
    private static final String CHALLENGE = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(Tokens.sha256(VERIFIER.getBytes(StandardCharsets.UTF_8)));

    private final ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
    private final ApplicationGrantRepository grantRepository = mock(ApplicationGrantRepository.class);
    private final ApplicationSessionRepository sessionRepository = mock(ApplicationSessionRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final DuplicateUserService duplicateUserService = mock(DuplicateUserService.class);
    private final JwtService jwtService = new JwtService(SECRET, 3600L, 3600L, 3600L);
    private final AuthorizationCodes codes = new AuthorizationCodes();

    private ApplicationTokenService service;
    private Application application;

    @BeforeEach
    void setUp() {
        service = new ApplicationTokenService(applicationRepository, grantRepository, sessionRepository,
                userRepository, duplicateUserService, jwtService, codes, 2_592_000L);
        application = Application.builder().id(APP).name("Overlay").build();
        when(applicationRepository.findByIdAndActiveTrue(APP)).thenReturn(Optional.of(application));
        when(duplicateUserService.resolvePrimaryUserId(USER)).thenReturn(USER);
        when(userRepository.findByIdAndActiveTrue(USER))
                .thenReturn(Optional.of(User.builder().id(USER).name("Player").build()));
        when(grantRepository.findById(any())).thenReturn(Optional.empty());
    }

    private String code() {
        return codes.issue(new AuthorizationCodes.Pending(APP, USER, EnumSet.of(ApplicationScope.IDENTIFY),
                REDIRECT, CHALLENGE));
    }

    private static TokenRequest codeRequest(String code, String verifier, String secret) {
        return new TokenRequest("authorization_code", code, REDIRECT, APP, secret, verifier, null);
    }

    @Nested
    class AuthorizationCode {

        @Test
        void opensASessionThatStoresOnlyTheRefreshTokenHash() {
            TokenResponse response = service.exchange(codeRequest(code(), VERIFIER, null), null);

            ArgumentCaptor<ApplicationSession> session = ArgumentCaptor.forClass(ApplicationSession.class);
            verify(sessionRepository).save(session.capture());
            assertThat(session.getValue().getRefreshTokenHash()).isEqualTo(Tokens.hash(response.refreshToken()));
            JwtService.VerifiedToken access = jwtService.verify(response.accessToken());
            assertThat(access.type()).isEqualTo(JwtService.TYPE_APPLICATION);
            assertThat(access.applicationId()).isEqualTo(APP);
            assertThat(access.playerId()).isEqualTo(USER);
            assertThat(access.scope()).isEqualTo("identify");
        }

        @Test
        void aCodeWorksOnce() {
            String code = code();
            service.exchange(codeRequest(code, VERIFIER, null), null);

            assertThatThrownBy(() -> service.exchange(codeRequest(code, VERIFIER, null), null))
                    .isInstanceOf(UnauthorizedException.class);
        }

        @Test
        void aWrongVerifierIsRefused() {
            assertThatThrownBy(() -> service.exchange(codeRequest(code(), "x".repeat(43), null), null))
                    .isInstanceOf(UnauthorizedException.class);
        }

        @Test
        void aConfidentialApplicationNeedsItsSecret() {
            application.setSecretHash(Tokens.hash("s3cret"));
            String basic = "Basic " + Base64.getEncoder()
                    .encodeToString((APP + ":s3cret").getBytes(StandardCharsets.UTF_8));

            assertThatThrownBy(() -> service.exchange(codeRequest(code(), VERIFIER, "wrong"), null))
                    .isInstanceOf(UnauthorizedException.class);
            assertThat(service.exchange(codeRequest(code(), VERIFIER, null), basic).accessToken()).isNotBlank();
        }
    }

    @Nested
    class ClientCredentials {

        private TokenRequest request(String secret) {
            return new TokenRequest("client_credentials", null, null, APP, secret, null, null);
        }

        @Test
        void aConfidentialApplicationGetsATokenForItselfWithItsOwnScopesAndNoRefreshToken() {
            application.setSecretHash(Tokens.hash("s3cret"));
            application.setScopes(EnumSet.of(ApplicationScope.SUPPORTERS_MANAGE));

            TokenResponse response = service.exchange(request("s3cret"), null);

            JwtService.VerifiedToken access = jwtService.verify(response.accessToken());
            assertThat(access.subject()).isNull();
            assertThat(access.applicationId()).isEqualTo(APP);
            assertThat(access.scope()).isEqualTo("supporters.manage webhooks.manage");
            assertThat(response.refreshToken()).isNull();
        }

        @Test
        void aPublicClientAndAWrongSecretAreRefused() {
            assertThatThrownBy(() -> service.exchange(request(null), null))
                    .isInstanceOf(UnauthorizedException.class);
            application.setSecretHash(Tokens.hash("s3cret"));
            assertThatThrownBy(() -> service.exchange(request("wrong"), null))
                    .isInstanceOf(UnauthorizedException.class);
        }
    }

    @Nested
    class Refresh {

        private ApplicationSession session(UUID applicationId) {
            ApplicationSession session = ApplicationSession.builder().applicationId(applicationId).userId(USER)
                    .refreshTokenHash(Tokens.hash("old")).refreshTokenExpiresAt(Instant.now().plusSeconds(60))
                    .build();
            when(sessionRepository.findByRefreshTokenHashForUpdate(Tokens.hash("old")))
                    .thenReturn(Optional.of(session));
            return session;
        }

        private TokenRequest request() {
            return new TokenRequest("refresh_token", null, null, APP, null, null, "old");
        }

        @Test
        void rotatesTheRefreshTokenAndKeepsTheGrantScopes() {
            ApplicationSession session = session(APP);
            when(grantRepository.findById(any())).thenReturn(Optional.of(ApplicationGrant.builder()
                    .scopes(EnumSet.of(ApplicationScope.MISSIONS_READ)).build()));

            TokenResponse response = service.exchange(request(), null);

            assertThat(response.refreshToken()).isNotEqualTo("old");
            assertThat(session.getRefreshTokenHash()).isEqualTo(Tokens.hash(response.refreshToken()));
            assertThat(response.scope()).isEqualTo("missions.read");
        }

        @Test
        void aTokenFromAnotherApplicationIsRefused() {
            session(UUID.randomUUID());

            assertThatThrownBy(() -> service.exchange(request(), null)).isInstanceOf(UnauthorizedException.class);
        }
    }
}
