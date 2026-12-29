package com.accsaber.backend.repository.mission;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.model.entity.mission.Event;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.user.User;

import jakarta.persistence.EntityManager;

class MissionSettleQueryTest extends PostgresQueryTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private UserMissionRepository userMissionRepository;

    private Event event;
    private MissionTemplate streakTemplate;

    @BeforeEach
    void seed() {
        event = Event.builder().title("Settle").slug("settle-" + UUID.randomUUID())
                .startsAt(NOW.minus(21, ChronoUnit.DAYS)).endsAt(NOW.plus(7, ChronoUnit.DAYS)).build();
        entityManager.persist(event);
        streakTemplate = persistTemplate(MissionType.STREAK_SUM_N);
    }

    private MissionTemplate persistTemplate(MissionType type) {
        MissionTemplate template = MissionTemplate.builder().code("settle_" + UUID.randomUUID()).name("Settle")
                .description("Settle").type(type).pool(MissionPool.event).event(event).build();
        entityManager.persist(template);
        return template;
    }

    private User persistUser(long id, boolean banned) {
        User user = User.builder().id(id).name("Player " + id).country("ES").banned(banned).build();
        entityManager.persist(user);
        return user;
    }

    private UUID persistMission(User user, MissionTemplate template, Consumer<UserMission> setup) {
        UserMission mission = UserMission.builder().user(user).template(template).pool(MissionPool.event)
                .expiresAt(NOW.plus(7, ChronoUnit.DAYS)).build();
        setup.accept(mission);
        entityManager.persist(mission);
        entityManager.flush();
        return mission.getId();
    }

    private Consumer<UserMission> streaks(int progress, Instant earnedAt) {
        return m -> {
            m.setTargetCount(125);
            m.setProgressCount(progress);
            m.setCompletedAt(earnedAt);
        };
    }

    @Test
    void findsReachedMissionsInTheOrderTheyWereEarned() {
        User alice = persistUser(76561190000000201L, false);
        UUID unstamped = persistMission(alice, streakTemplate, streaks(200, null));
        UUID later = persistMission(persistUser(76561190000000202L, false), streakTemplate,
                streaks(125, NOW.minus(1, ChronoUnit.DAYS)));
        UUID earlier = persistMission(persistUser(76561190000000203L, false), streakTemplate,
                streaks(180, NOW.minus(2, ChronoUnit.DAYS)));
        UUID daily = persistMission(persistUser(76561190000000207L, false), streakTemplate, m -> {
            streaks(125, NOW).accept(m);
            m.setPool(MissionPool.daily);
        });
        persistMission(persistUser(76561190000000204L, false), streakTemplate, streaks(124, null));
        persistMission(persistUser(76561190000000205L, true), streakTemplate, streaks(150, null));
        persistMission(alice, persistTemplate(MissionType.XP_IN_WINDOW), m -> {
            m.setTargetXp(8000);
            m.setProgressCount(7999);
        });

        assertThat(userMissionRepository.findReachedMissionIds()).containsExactly(earlier, later, daily, unstamped);
    }

    @Test
    void aStaleProgressWriteDoesNotReopenAClaimedMission() {
        UUID id = persistMission(persistUser(76561190000000206L, false), streakTemplate, streaks(130, null));
        entityManager.clear();
        UserMission stale = entityManager.find(UserMission.class, id);
        entityManager.createNativeQuery("UPDATE user_missions SET status = 'completed' WHERE id = :id")
                .setParameter("id", id).executeUpdate();

        stale.setProgressCount(140);

        assertThat(userMissionRepository.claimCompletion(id, NOW)).isZero();
        entityManager.clear();
        assertThat(entityManager.find(UserMission.class, id).getStatus()).isEqualTo(MissionStatus.completed);
    }
}
