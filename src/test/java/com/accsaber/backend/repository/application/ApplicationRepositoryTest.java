package com.accsaber.backend.repository.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.application.ApplicationGrant;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.model.entity.application.ApplicationSession;
import com.accsaber.backend.model.entity.user.User;

import jakarta.persistence.EntityManager;

class ApplicationRepositoryTest extends PostgresQueryTest {

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private ApplicationRepository applicationRepository;
    @Autowired
    private ApplicationGrantRepository grantRepository;
    @Autowired
    private ApplicationSessionRepository sessionRepository;

    private User player;
    private Application application;

    @BeforeEach
    void seed() {
        player = User.builder().id(1L).name("Player").country("ES").build();
        entityManager.persist(player);
        application = Application.builder().owner(player).name("Café Bot")
                .redirectUris(List.of("https://example.com/callback")).build();
        entityManager.persist(application);
        entityManager.persist(ApplicationGrant.builder().application(application).user(player)
                .scopes(EnumSet.of(ApplicationScope.IDENTIFY, ApplicationScope.CLANS_CHAT_READ)).build());
        entityManager.persist(ApplicationSession.builder().applicationId(application.getId()).userId(1L)
                .refreshTokenHash("a".repeat(64)).refreshTokenExpiresAt(Instant.now().plusSeconds(60))
                .lastUsedAt(Instant.now()).build());
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void theAdminListCountsPerRowAndSearchesTheApplicationAndItsOwner() {
        var page = org.springframework.data.domain.PageRequest.of(0, 20,
                org.springframework.data.domain.Sort.by("owner.name"));

        var byOwner = applicationRepository.findAdminRows("play", true, page);

        assertThat(byOwner.getContent()).singleElement().satisfies(row -> {
            assertThat(row.getApplication().getId()).isEqualTo(application.getId());
            assertThat(row.getAuthorizedPlayers()).isEqualTo(1);
            assertThat(row.getWebhooks()).isZero();
        });
        assertThat(applicationRepository.findAdminRows("cafe", null, page).getTotalElements()).isEqualTo(1);
        assertThat(applicationRepository.findAdminRows(null, false, page)).isEmpty();
        assertThat(applicationRepository.findAdminRows("nobody", null, page)).isEmpty();
    }

    @Test
    void aNameIsFoundWhateverItsAccentsOrCase() {
        assertThat(applicationRepository.findActiveIdByName("cafe bot")).contains(application.getId());
        assertThat(applicationRepository.findActiveIdByName("Other Bot")).isEmpty();
    }

    @Test
    void aGrantReadsItsScopesAndRedirectUrisBackFromJsonb() {
        List<ApplicationGrant> grants = grantRepository.findAuthorized(1L);

        assertThat(grants).hasSize(1);
        assertThat(grants.get(0).getScopes())
                .containsExactlyInAnyOrder(ApplicationScope.IDENTIFY, ApplicationScope.CLANS_CHAT_READ);
        assertThat(grants.get(0).getApplication().getRedirectUris()).containsExactly("https://example.com/callback");
    }

    @Test
    void revokingAGrantDeletesItsSessions() {
        assertThat(sessionRepository.findByRefreshTokenHashForUpdate("a".repeat(64))).isPresent();

        assertThat(grantRepository.deleteGrant(application.getId(), 1L)).isEqualTo(1);
        entityManager.clear();

        assertThat(sessionRepository.count()).isZero();
    }

    @Test
    void turningAnApplicationOffDeletesEveryGrantAndOnlyExpiredSessionsArePurged() {
        assertThat(sessionRepository.deleteExpired(Instant.now())).isZero();
        assertThat(sessionRepository.deleteExpired(Instant.now().plusSeconds(120))).isEqualTo(1);
        assertThat(grantRepository.deleteByApplication(application.getId())).isEqualTo(1);
    }
}
