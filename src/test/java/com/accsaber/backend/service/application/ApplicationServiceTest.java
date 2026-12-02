package com.accsaber.backend.service.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.model.dto.request.application.ApplicationRequest;
import com.accsaber.backend.model.dto.response.application.ApplicationCredentialsResponse;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.application.ApplicationGrantRepository;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.repository.webhook.WebhookSubscriptionRepository;
import com.accsaber.backend.service.webhook.WebhookSubscriptions;
import com.accsaber.backend.service.staff.JwtService;
import com.accsaber.backend.util.Tokens;

class ApplicationServiceTest {

    private static final long OWNER = 7L;

    private final ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
    private final ApplicationGrantRepository grantRepository = mock(ApplicationGrantRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final ApplicationRevocations revocations = new ApplicationRevocations(
            new JwtService(Base64.getEncoder().encodeToString(new byte[32]), 3600L, 3600L, 3600L));
    private final WebhookSubscriptionRepository webhookRepository = mock(WebhookSubscriptionRepository.class);

    private ApplicationService service;
    private ApplicationAdminService adminService;

    @BeforeEach
    void setUp() {
        ApplicationRules rules = new ApplicationRules(applicationRepository, grantRepository, webhookRepository,
                org.mockito.Mockito.mock(com.accsaber.backend.repository.chat.ChatRelayRepository.class),
                new WebhookSubscriptions(webhookRepository), revocations);
        service = new ApplicationService(applicationRepository, grantRepository, userRepository, revocations, rules,
                new ApplicationMapper());
        adminService = new ApplicationAdminService(applicationRepository, grantRepository, webhookRepository, rules,
                revocations, new ApplicationMapper());
        User owner = User.builder().id(OWNER).name("Owner").build();
        when(userRepository.requireActive(OWNER)).thenReturn(owner);
        when(applicationRepository.findActiveIdByName(any())).thenReturn(Optional.empty());
        when(applicationRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(applicationRepository.requireOwned(any(), any())).thenCallRealMethod();
    }

    private static ApplicationRequest request(String redirectUri, Boolean confidential) {
        return new ApplicationRequest("Overlay", null, List.of(redirectUri), confidential);
    }

    @Test
    void aSixthActiveApplicationIsRefused() {
        when(applicationRepository.countByOwner_IdAndActiveTrue(OWNER))
                .thenReturn((long) ApplicationRules.MAX_ACTIVE_PER_OWNER);

        assertThatThrownBy(() -> service.create(OWNER, request("https://example.com/cb", null)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void aNameAnotherActiveApplicationHasIsRefused() {
        when(applicationRepository.findActiveIdByName("Overlay")).thenReturn(Optional.of(UUID.randomUUID()));

        assertThatThrownBy(() -> service.create(OWNER, request("https://example.com/cb", null)))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void plainHttpIsOnlyAllowedOnLocalhost() {
        assertThatThrownBy(() -> service.create(OWNER, request("http://example.com/cb", null)))
                .isInstanceOf(ValidationException.class);
        assertThat(service.create(OWNER, request("http://localhost:3000/cb", null)).application().redirectUris())
                .containsExactly("http://localhost:3000/cb");
    }

    @Test
    void aConfidentialApplicationStoresOnlyTheSecretHash() {
        ApplicationCredentialsResponse created = service.create(OWNER, request("https://example.com/cb", true));

        ArgumentCaptor<Application> saved = ArgumentCaptor.forClass(Application.class);
        verify(applicationRepository).save(saved.capture());
        assertThat(saved.getValue().getSecretHash()).isEqualTo(Tokens.hash(created.secret()));
        assertThat(service.create(OWNER, request("https://example.com/cb", null)).secret()).isNull();
    }

    @Test
    void onlyScopesAPlayerCannotGrantGoOnAnApplication() {
        UUID id = UUID.randomUUID();
        Application application = Application.builder().id(id).name("Bot")
                .owner(User.builder().id(OWNER).name("Owner").build()).build();
        when(applicationRepository.requireActive(id)).thenReturn(application);

        assertThatThrownBy(() -> adminService.setScopes(id, java.util.EnumSet.of(ApplicationScope.IDENTIFY)))
                .isInstanceOf(ValidationException.class);
        assertThat(adminService.setScopes(id, java.util.EnumSet.of(ApplicationScope.SUPPORTERS_MANAGE)).scopes())
                .containsExactly(ApplicationScope.SUPPORTERS_MANAGE);
        assertThat(revocations.isRevoked(id, null, Instant.now().minusSeconds(5))).isTrue();
    }

    @Test
    void anApplicationStaffTurnedOffStaysOffForItsOwner() {
        UUID id = UUID.randomUUID();
        Application application = Application.builder().id(id).name("Spam")
                .owner(User.builder().id(OWNER).name("Owner").build()).build();
        when(applicationRepository.require(id)).thenReturn(application);
        when(applicationRepository.findByIdAndOwner_Id(id, OWNER)).thenReturn(Optional.of(application));

        assertThat(adminService.setActive(id, false, " abuse ", UUID.randomUUID()).application().suspensionReason())
                .isEqualTo("abuse");
        assertThat(application.isActive()).isFalse();
        assertThatThrownBy(() -> service.setActive(OWNER, id, true))
                .isInstanceOf(com.accsaber.backend.exception.ForbiddenException.class);

        adminService.setActive(id, true, null, UUID.randomUUID());
        assertThat(application.isActive()).isTrue();
        assertThat(application.getSuspendedAt()).isNull();
    }

    @Test
    void turningAnApplicationOffRemovesItsGrantsAndItsLiveTokens() {
        UUID id = UUID.randomUUID();
        Application application = Application.builder().id(id).name("Overlay")
                .owner(User.builder().id(OWNER).name("Owner").build()).build();
        when(applicationRepository.findByIdAndOwner_Id(id, OWNER)).thenReturn(Optional.of(application));
        Instant issuedBefore = Instant.now().minusSeconds(5);

        service.setActive(OWNER, id, false);

        verify(grantRepository).deleteByApplication(id);
        verify(webhookRepository).deleteByApplication(id);
        assertThat(application.isActive()).isFalse();
        assertThat(revocations.isRevoked(id, 99L, issuedBefore)).isTrue();
    }
}
