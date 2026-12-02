package com.accsaber.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Base64;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.application.ApplicationRevocations;
import com.accsaber.backend.service.player.DuplicateUserService;
import com.accsaber.backend.service.staff.JwtService;

class ApplicationTokenAuthenticatorTest {

    private static final UUID APP = UUID.randomUUID();
    private static final long USER = 7L;

    @RestController
    static class Routes {

        @RequiresScope(ApplicationScope.NOTIFICATIONS_READ)
        @GetMapping("/v1/notifications")
        public void scoped() {
        }

        @RequiresScope(ApplicationScope.SUPPORTERS_MANAGE)
        @PostMapping("/v1/supporters/assign")
        public void applicationOnly() {
        }

        @GetMapping("/v1/trades")
        public void firstPartyOnly() {
        }
    }

    private final JwtService jwtService = new JwtService(Base64.getEncoder().encodeToString(new byte[32]), 3600L,
            3600L, 3600L);
    private final ApplicationRevocations revocations = new ApplicationRevocations(jwtService);
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    private ApplicationTokenAuthenticator authenticator;

    @BeforeEach
    void setUp() {
        StaticApplicationContext context = new StaticApplicationContext();
        context.registerSingleton("routes", Routes.class);
        context.refresh();
        RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
        mapping.setApplicationContext(context);
        mapping.afterPropertiesSet();

        UserRepository userRepository = mock(UserRepository.class);
        DuplicateUserService duplicateUserService = mock(DuplicateUserService.class);
        when(duplicateUserService.resolvePrimaryUserId(USER)).thenReturn(USER);
        when(userRepository.findByIdAndActiveTrue(USER))
                .thenReturn(Optional.of(User.builder().id(USER).name("Player").build()));
        authenticator = new ApplicationTokenAuthenticator(mapping, revocations, userRepository,
                duplicateUserService);
    }

    private PlayerUserDetails authenticate(String path, Set<ApplicationScope> scopes) {
        Authentication authentication = authenticate("GET", path, USER, scopes);
        return authentication == null ? null : (PlayerUserDetails) authentication.getPrincipal();
    }

    private Authentication authenticate(String method, String path, Long userId, Set<ApplicationScope> scopes) {
        JwtService.VerifiedToken token = jwtService
                .verify(jwtService.generateApplicationAccessToken(userId, APP, scopes));
        return authenticator.authenticate(token, new MockHttpServletRequest(method, path), response);
    }

    @Test
    void aGrantedScopeLogsTheApplicationInAsThePlayer() {
        PlayerUserDetails details = authenticate("/v1/notifications",
                EnumSet.of(ApplicationScope.NOTIFICATIONS_READ));

        assertThat(details.getUserId()).isEqualTo(USER);
        assertThat(details.getStaffRole()).isNull();
    }

    @Test
    void aRouteWithNoScopeStaysLoggedOutWhateverTheTokenHolds() {
        assertThat(authenticate("/v1/trades", EnumSet.allOf(ApplicationScope.class))).isNull();
    }

    @Test
    void aMissingScopeIsRefusedAndNamed() {
        assertThat(authenticate("/v1/notifications", EnumSet.of(ApplicationScope.IDENTIFY))).isNull();
        assertThat(response.getHeader(HttpHeaders.WWW_AUTHENTICATE)).contains("scope=\"notifications.read\"");
    }

    @Test
    void aClientCredentialsTokenLogsInAsTheApplicationAndNeverAsAPlayer() {
        Set<ApplicationScope> scopes = EnumSet.of(ApplicationScope.SUPPORTERS_MANAGE);

        Authentication asItself = authenticate("POST", "/v1/supporters/assign", null, scopes);
        Authentication forAPlayer = authenticate("POST", "/v1/supporters/assign", USER, scopes);

        assertThat(asItself).isInstanceOf(ApplicationAuthentication.class);
        assertThat(asItself.getPrincipal()).isEqualTo(APP);
        assertThat(asItself.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_APPLICATION");
        assertThat(forAPlayer.getPrincipal()).isInstanceOf(PlayerUserDetails.class);
    }

    @Test
    void aRevokedApplicationLosesItsOwnTokens() {
        revocations.revokeApplication(APP);

        assertThat(authenticate("POST", "/v1/supporters/assign", null,
                EnumSet.of(ApplicationScope.SUPPORTERS_MANAGE))).isNull();
    }

    @Test
    void aRevokedGrantIsRefused() {
        revocations.revoke(APP, USER);

        assertThat(authenticate("/v1/notifications", EnumSet.of(ApplicationScope.NOTIFICATIONS_READ))).isNull();
    }
}
