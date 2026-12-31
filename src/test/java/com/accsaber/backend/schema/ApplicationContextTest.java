package com.accsaber.backend.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.accsaber.backend.model.dto.request.score.SubmitScoreRequest;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.service.score.ScoreService;
import com.accsaber.backend.websocket.IngestionLeaderLock;

import jakarta.persistence.EntityManager;

@Tag("integration")
@Testcontainers
@ActiveProfiles("prod")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "accsaber.jwt.secret=aW50ZWdyYXRpb24tdGVzdC1zaWduaW5nLXNlY3JldC10aGF0LWlzLWxvbmctZW5vdWdoLWZvci1obWFjLXNoYTI1Ng==",
        "accsaber.platforms.beatleader.websocket-url=",
        "accsaber.platforms.scoresaber.websocket-url=",
        "accsaber.backfill.on-startup=false"
})
class ApplicationContextTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    @Autowired
    private ApplicationContext context;

    @Autowired
    private IngestionLeaderLock leaderLock;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private MapDifficultyRepository mapDifficultyRepository;

    @Autowired
    private ScoreService scoreService;

    @LocalServerPort
    private int port;

    @Test
    @DisplayName("the production profile wires a complete application context")
    void contextLoads() {
        assertThat(context.getBeanDefinitionCount()).isPositive();
    }

    @Test
    @DisplayName("score ingestion leadership can be taken against a real database")
    void leadershipIsObtainable() {
        assertThat(leaderLock.acquire())
                .as("a lone instance must win the advisory lock, or it would ingest nothing")
                .isTrue();
    }

    @Test
    @DisplayName("a JSON body over 10 MB is refused before it is read whole")
    void hugeJsonBodyIsRefused() throws Exception {
        assertThat(loginStatus(9)).isEqualTo(401);
        assertThat(loginStatus(11)).isEqualTo(400);
    }

    @Test
    @DisplayName("a score that a backfill imports completes the mission it was set for")
    void importedScoreCompletesItsMission() {
        UserMission mission = transactionTemplate.execute(status -> persistOpenSnipe());
        MapDifficulty detached = mapDifficultyRepository
                .findByIdAndActiveTrueWithCategory(mission.getTargetMapDifficulty().getId()).orElseThrow();
        SubmitScoreRequest request = new SubmitScoreRequest();
        request.setUserId(mission.getUser().getId());
        request.setMapDifficultyId(detached.getId());
        request.setScore(950_000);
        request.setScoreNoMods(950_000);
        request.setRank(189);
        request.setRankWhenSet(189);
        request.setTimeSet(Instant.now());

        scoreService.submitForBackfill(request, detached, 5.0);

        assertThat(entityManager.find(UserMission.class, mission.getId()).getStatus())
                .isEqualTo(MissionStatus.completed);
        assertThat(entityManager.find(User.class, request.getUserId()).getTotalXp()).isGreaterThan(601);
    }

    private UserMission persistOpenSnipe() {
        Category category = entityManager
                .createQuery("SELECT c FROM Category c WHERE c.code = 'true_acc'", Category.class).getSingleResult();
        MissionTemplate template = entityManager
                .createQuery("SELECT t FROM MissionTemplate t WHERE t.type = :type", MissionTemplate.class)
                .setParameter("type", MissionType.SNIPE_PLAYER_ON_MAP).setMaxResults(1).getSingleResult();
        User player = User.builder().id(76561190000000301L).name("Player").country("ES").build();
        entityManager.persist(player);
        Map map = Map.builder().songName("Song").songAuthor("Artist").songHash("imported").mapAuthor("Mapper")
                .beatsaverCode("1a").build();
        entityManager.persist(map);
        MapDifficulty difficulty = MapDifficulty.builder().map(map).category(category).difficulty(Difficulty.EASY)
                .characteristic("Standard").status(MapDifficultyStatus.RANKED).maxScore(1_000_000)
                .rankedAt(Instant.EPOCH).build();
        entityManager.persist(difficulty);
        UserMission mission = UserMission.builder().user(player).template(template).pool(MissionPool.weekly)
                .category(category).targetMapDifficulty(difficulty).targetScore(940_000).xpReward(601)
                .expiresAt(Instant.now().plusSeconds(600)).build();
        entityManager.persist(mission);
        return mission;
    }

    private int loginStatus(int paddingMegabytes) throws Exception {
        String body = "{\"identifier\":\"nobody\",\"password\":\"wrong\",\"padding\":\""
                + "a".repeat(paddingMegabytes * 1024 * 1024) + "\"}";
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/staff/auth/login"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(), BodyHandlers.discarding()).statusCode();
        }
    }
}
