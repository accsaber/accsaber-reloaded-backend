package com.accsaber.backend.service.milestone;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.model.dto.MilestoneQuerySpec;
import com.accsaber.backend.model.dto.MilestoneQuerySpec.FilterSpec;
import com.accsaber.backend.model.dto.MilestoneQuerySpec.HavingSpec;
import com.accsaber.backend.model.dto.MilestoneQuerySpec.SelectSpec;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.Modifier;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.milestone.Milestone;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.model.entity.score.ScoreModifierLink;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.service.milestone.MilestoneQueryBuilderService.Progress;
import com.accsaber.backend.service.milestone.source.ItemSources;
import com.accsaber.backend.service.milestone.source.MapSources;
import com.accsaber.backend.service.milestone.source.MilestoneSourceRegistry;
import com.accsaber.backend.service.milestone.source.PlayerSources;
import com.accsaber.backend.service.milestone.source.ProgressSources;
import com.accsaber.backend.service.milestone.source.ProgressionSources;
import com.accsaber.backend.service.milestone.source.ScoreSources;
import com.accsaber.backend.service.milestone.sql.MilestoneSqlCompiler;

import jakarta.persistence.EntityManager;

@Import({ MilestoneSourceRegistry.class, MilestoneSqlCompiler.class, ScoreSources.class, MapSources.class,
        PlayerSources.class, ProgressionSources.class, ItemSources.class, ProgressSources.class,
        MilestoneQueryBuilderService.class })
class MilestoneCountProgressQueryTest extends PostgresQueryTest {

    private static final List<FilterSpec> ACTIVE = List.of(new FilterSpec("active", "=", true));

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private MilestoneQueryBuilderService queryBuilderService;

    private Category category;
    private User player;

    @BeforeEach
    void seed() {
        category = entityManager
                .createQuery("SELECT c FROM Category c WHERE c.code = 'tech_acc' AND c.active = true", Category.class)
                .getSingleResult();
        player = User.builder().id(1L).name("Player").country("ES").build();
        entityManager.persist(player);
        score(difficulty("a"), 990_000);
        score(difficulty("b"), 980_000);
        score(difficulty("c"), 950_000);
        difficulty("d");
    }

    @Test
    @DisplayName("an every-map milestone counts the maps at the target out of every ranked map")
    void countsMapsAtTheTarget() {
        Progress progress = queryBuilderService.evaluateProgress(accuracyOnEveryMap(0.98), player.getId());

        assertThat(progress.value()).isNull();
        assertThat(progress.gateFraction()).isEqualTo(0.5);
    }

    @Test
    @DisplayName("the count is full exactly when the worst score reaches the target")
    void fullCountMatchesCompletion() {
        score(difficulty("e"), 960_000);
        score(entityManager.createQuery("SELECT d FROM MapDifficulty d WHERE d.map.songHash = 'd'",
                MapDifficulty.class).getSingleResult(), 970_000);

        Progress reached = queryBuilderService.evaluateProgress(accuracyOnEveryMap(0.95), player.getId());
        Progress missed = queryBuilderService.evaluateProgress(accuracyOnEveryMap(0.955), player.getId());

        assertThat(reached.value()).isEqualTo(0.95);
        assertThat(reached.gateFraction()).isEqualTo(1.0);
        assertThat(missed.value()).isEqualTo(0.95);
        assertThat(missed.gateFraction()).isEqualTo(0.8);
    }

    @ParameterizedTest
    @ValueSource(strings = { "Training Wheels", "Chemical Warfare" })
    @DisplayName("a modified play still counts once per map after a clean score replaces it")
    void modifiedPlaysSurviveBeingReplaced(String title) throws Exception {
        modifiedPlay("a", false);
        modifiedPlay("a", false);
        modifiedPlay("b", true);

        assertThat(evaluateShipped(title)).isEqualTo(1.0);
    }

    @ParameterizedTest
    @ValueSource(strings = { "Purification begins", "Like an angel" })
    @DisplayName("a clean score still counts once per map after a modified one replaces it")
    void cleanScoresSurviveBeingReplaced(String title) throws Exception {
        entityManager.createQuery("UPDATE Score s SET s.active = false").executeUpdate();
        modifiedPlay("a", false);
        modifiedPlay("d", false);

        assertThat(evaluateShipped(title)).isEqualTo(3.0);
    }

    private Double evaluateShipped(String title) throws Exception {
        MilestoneQuerySpec spec = MilestoneQuerySpecCorpusTest.corpus().stream()
                .filter(entry -> entry.title().equals(title)).findFirst().orElseThrow().querySpec();
        return queryBuilderService.evaluate(spec, player.getId(), null);
    }

    private void modifiedPlay(String hash, boolean partial) {
        MapDifficulty difficulty = entityManager
                .createQuery("SELECT d FROM MapDifficulty d WHERE d.map.songHash = :hash", MapDifficulty.class)
                .setParameter("hash", hash).getSingleResult();
        Modifier modifier = entityManager
                .createQuery("SELECT m FROM Modifier m WHERE m.code = 'FS'", Modifier.class).getSingleResult();
        Score score = Score.builder().user(player).mapDifficulty(difficulty).score(900_000).scoreNoMods(900_000)
                .rank(1).rankWhenSet(1).ap(100.0).weightedAp(100.0).active(false).partial(partial).build();
        entityManager.persist(score);
        entityManager.persist(ScoreModifierLink.builder().score(score).modifier(modifier).build());
        entityManager.flush();
    }

    private Milestone accuracyOnEveryMap(double target) {
        MilestoneQuerySpec rankedMaps = new MilestoneQuerySpec(new SelectSpec("COUNT", "id"), "map_difficulties",
                ACTIVE);
        return Milestone.builder().category(category).targetValue(target)
                .querySpec(new MilestoneQuerySpec(new SelectSpec("MIN", "accuracy"), "scores", ACTIVE,
                        new HavingSpec("COUNT_DISTINCT", "map_difficulty_id", ">=", null, rankedMaps),
                        null, null, null, null, null))
                .build();
    }

    private void score(MapDifficulty difficulty, int value) {
        entityManager.persist(Score.builder().user(player).mapDifficulty(difficulty).score(value).scoreNoMods(value)
                .rank(1).rankWhenSet(1).ap(100.0).weightedAp(100.0).active(true).build());
        entityManager.flush();
    }

    private MapDifficulty difficulty(String hash) {
        Map map = Map.builder().songName("Song").songAuthor("Artist").songHash(hash).mapAuthor("Mapper")
                .beatsaverCode(hash).build();
        entityManager.persist(map);
        MapDifficulty difficulty = MapDifficulty.builder().map(map).category(category).difficulty(Difficulty.EXPERT)
                .characteristic("Standard").status(MapDifficultyStatus.RANKED).maxScore(1_000_000).build();
        entityManager.persist(difficulty);
        return difficulty;
    }
}
