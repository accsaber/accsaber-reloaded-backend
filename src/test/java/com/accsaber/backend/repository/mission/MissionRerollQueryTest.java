package com.accsaber.backend.repository.mission;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.user.User;

import jakarta.persistence.EntityManager;

class MissionRerollQueryTest extends PostgresQueryTest {

    private static final Instant WEEK_START = Instant.now().truncatedTo(ChronoUnit.HOURS).minus(Duration.ofDays(2));

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private UserMissionRepository userMissionRepository;

    @Test
    void countsOnlyYourOwnRerollsOfThisWeek() {
        MissionTemplate template = MissionTemplate.builder().code("reroll_" + UUID.randomUUID()).name("Reroll")
                .description("Reroll").type(MissionType.PLAY_N_MAPS).pool(MissionPool.daily).build();
        entityManager.persist(template);
        User alice = persistUser(76561190000000301L);
        User bob = persistUser(76561190000000302L);
        persistMission(alice, template, MissionStatus.rerolled, WEEK_START);
        persistMission(alice, template, MissionStatus.rerolled, WEEK_START.plusSeconds(60));
        persistMission(alice, template, MissionStatus.rerolled, WEEK_START.minusSeconds(1));
        persistMission(alice, template, MissionStatus.voided, WEEK_START);
        persistMission(bob, template, MissionStatus.rerolled, WEEK_START);

        assertThat(userMissionRepository.countRerolledSince(alice.getId(), WEEK_START)).isEqualTo(2);
    }

    private User persistUser(long id) {
        User user = User.builder().id(id).name("Player " + id).country("ES").build();
        entityManager.persist(user);
        return user;
    }

    private void persistMission(User user, MissionTemplate template, MissionStatus status, Instant assignedAt) {
        UserMission mission = UserMission.builder().user(user).template(template).pool(MissionPool.daily)
                .status(status).expiresAt(WEEK_START.plus(Duration.ofDays(7))).build();
        entityManager.persist(mission);
        entityManager.flush();
        entityManager.createNativeQuery("UPDATE user_missions SET assigned_at = :at WHERE id = :id")
                .setParameter("at", assignedAt).setParameter("id", mission.getId()).executeUpdate();
    }
}
