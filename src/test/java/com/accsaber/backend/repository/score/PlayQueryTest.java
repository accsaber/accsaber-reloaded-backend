package com.accsaber.backend.repository.score;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyMetadata;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.map.MapNoteLayout;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.entity.user.UserCategorySkill;
import com.accsaber.backend.repository.CategoryRepository;
import com.accsaber.backend.repository.map.MapNoteLayoutRepository;
import com.accsaber.backend.repository.score.PlayRepository.PlayCount;
import com.accsaber.backend.repository.score.PlayRepository.PlayCycle;
import com.accsaber.backend.repository.score.PlayRepository.PlayView;

import jakarta.persistence.EntityManager;

class PlayQueryTest extends PostgresQueryTest {

    private static final Instant ENDED = Instant.parse("2026-12-17T15:40:02.120Z");
    private static final long WINDOW = 10;

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private PlayRepository playRepository;
    @Autowired
    private ScoreRepository scoreRepository;
    @Autowired
    private MapNoteLayoutRepository layoutRepository;
    @Autowired
    private CategoryRepository categoryRepository;

    @Test
    void retriedPlayIsStoredOnce() {
        entityManager.persist(User.builder().id(1L).name("player").country("ES").build());
        UUID difficultyId = difficulty("a", MapDifficultyStatus.RANKED).getId();
        entityManager.flush();
        UUID[] modifiers = { UUID.randomUUID(), UUID.randomUUID() };

        assertThat(playRepository.record(play(difficultyId, PlayEndType.restarted).swings(new byte[] { 5 })
                .wallHits(new byte[] { 4 }).pauseInfo(new Float[] { 44.5f, 3.2f }).pauses(1)
                .modifierIds(modifiers).build())).isEqualTo(1);
        assertThat(playRepository.record(play(difficultyId, PlayEndType.completed).build())).isZero();

        assertThat(playRepository.findAll()).singleElement().usingRecursiveComparison().isEqualTo(
                play(difficultyId, PlayEndType.restarted).swings(new byte[] { 5 }).wallHits(new byte[] { 4 })
                        .pauseInfo(new Float[] { 44.5f, 3.2f }).pauses(1).modifierIds(modifiers).build());
    }

    @Test
    void playWithoutAnEndTypeIsStored() {
        entityManager.persist(User.builder().id(1L).name("player").country("ES").build());
        UUID difficultyId = difficulty("a", MapDifficultyStatus.RANKED).getId();
        entityManager.flush();

        playRepository.record(play(difficultyId, null).build());

        assertThat(playRepository.findAll()).singleElement().extracting(Play::getEndType).isNull();
    }

    @Test
    void onlyPlayableDifficultiesWithoutALayoutAreListed() {
        MapDifficulty ranked = difficulty("a", MapDifficultyStatus.RANKED);
        MapDifficulty campaign = difficulty("b", MapDifficultyStatus.CAMPAIGN);
        MapDifficulty done = difficulty("c", MapDifficultyStatus.RANKED);
        difficulty("d", MapDifficultyStatus.QUEUE);
        MapDifficulty withoutTempo = difficulty("e", MapDifficultyStatus.RANKED);
        layoutRepository.save(new MapNoteLayout(done.getId(), new byte[] { 1 }, new byte[0], null));
        layoutRepository.save(new MapNoteLayout(withoutTempo.getId(), new byte[] { 1 }, null, null));
        entityManager.flush();

        assertThat(layoutRepository.findSomeWithIncompleteLayout())
                .containsExactlyInAnyOrder(ranked, campaign, withoutTempo);
    }

    @Test
    void onlyPlayableLayoutsWithoutDifficultiesAreRated() {
        MapDifficulty ranked = difficulty("a", MapDifficultyStatus.RANKED);
        MapDifficulty rated = difficulty("b", MapDifficultyStatus.RANKED);
        MapDifficulty queued = difficulty("c", MapDifficultyStatus.QUEUE);
        layoutRepository.save(new MapNoteLayout(ranked.getId(), new byte[] { 1 }, new byte[0], null));
        layoutRepository.save(new MapNoteLayout(rated.getId(), new byte[] { 1 }, new byte[0], new byte[] { 9 }));
        layoutRepository.save(new MapNoteLayout(queued.getId(), new byte[] { 1 }, new byte[0], null));
        entityManager.flush();

        assertThat(layoutRepository.findSomeWithoutDifficulties()).singleElement().satisfies(unrated -> {
            assertThat(unrated.getLayout().getMapDifficultyId()).isEqualTo(ranked.getId());
            assertThat(unrated.getMapDifficulty()).isEqualTo(ranked);
        });
    }

    @Test
    void lastTimeIsTheCompletedPlayBeforeAndHidesWhatTheViewerCannotSee() {
        MapDifficulty map = difficulty("a", MapDifficultyStatus.RANKED);
        User player = User.builder().id(1L).name("player").country("ES").build();
        entityManager.persist(player);
        entityManager.persist(score(player, map, ENDED.minusSeconds(900)));
        entityManager.flush();
        playRepository.record(play(map.getId(), PlayEndType.completed).build());
        playRepository.record(play(map.getId(), PlayEndType.quit).endedAt(ENDED.minusSeconds(300)).build());
        playRepository.record(play(map.getId(), PlayEndType.completed).endedAt(ENDED.minusSeconds(600))
                .cuts(new byte[] { 6 }).build());
        playRepository.record(play(map.getId(), PlayEndType.completed).endedAt(ENDED.minusSeconds(900))
                .cuts(new byte[] { 9 }).build());

        assertThat(playRepository.findCutsBefore(1L, map.getId(), ENDED, true, WINDOW))
                .hasValueSatisfying(cuts -> assertThat(cuts).containsExactly(6));
        assertThat(playRepository.findCutsBefore(1L, map.getId(), ENDED, false, WINDOW))
                .hasValueSatisfying(cuts -> assertThat(cuts).containsExactly(9));
        assertThat(playRepository.findCutsBefore(1L, map.getId(), ENDED.minusSeconds(900), true, WINDOW)).isEmpty();
    }

    @Test
    void playsOnOtherMapsAreTheCompletedOnesWithSwingsBeforeThisPlay() {
        MapDifficulty map = difficulty("a", MapDifficultyStatus.RANKED);
        MapDifficulty other = difficulty("b", MapDifficultyStatus.RANKED);
        User player = User.builder().id(1L).name("player").country("ES").build();
        entityManager.persist(player);
        entityManager.persist(score(player, other, ENDED.minusSeconds(900)));
        entityManager.flush();
        byte[] swings = { 1 };
        playRepository.record(play(map.getId(), PlayEndType.completed).swings(swings)
                .endedAt(ENDED.minusSeconds(100)).build());
        playRepository.record(play(other.getId(), PlayEndType.quit).swings(swings)
                .endedAt(ENDED.minusSeconds(200)).build());
        playRepository.record(play(other.getId(), PlayEndType.completed).swings(null)
                .endedAt(ENDED.minusSeconds(300)).build());
        playRepository.record(play(other.getId(), PlayEndType.completed).swings(swings)
                .endedAt(ENDED.minusSeconds(600)).build());
        playRepository.record(play(other.getId(), PlayEndType.completed).swings(swings)
                .endedAt(ENDED.minusSeconds(900)).build());
        playRepository.record(play(other.getId(), PlayEndType.completed).swings(swings)
                .endedAt(ENDED.plusSeconds(100)).build());

        assertThat(playRepository.findOnOtherMapsBefore(1L, map.getId(), ENDED, true, WINDOW, PageRequest.of(0, 9)))
                .extracting(Play::getEndedAt)
                .containsExactly(ENDED.minusSeconds(600), ENDED.minusSeconds(900));
        assertThat(playRepository.findOnOtherMapsBefore(1L, map.getId(), ENDED, false, WINDOW, PageRequest.of(0, 9)))
                .extracting(Play::getEndedAt).containsExactly(ENDED.minusSeconds(900));
    }

    @Test
    void nearestPlayersComeWithTheirPb() {
        Category tech = categoryRepository.requireActiveByCode("tech_acc");
        MapDifficulty map = difficulty("a", MapDifficultyStatus.RANKED);
        double[] skills = { 50, 58, 52, 70, 51 };
        for (int i = 0; i < skills.length; i++) {
            User player = User.builder().id(i + 1L).name("player").country("ES").banned(i == 4).build();
            entityManager.persist(player);
            entityManager.persist(UserCategorySkill.builder().user(player).category(tech).skillLevel(skills[i])
                    .activePlayers(5L).build());
            entityManager.persist(score(player, map, ENDED));
            entityManager.flush();
            playRepository.record(play(map.getId(), PlayEndType.completed).userId(i + 1L)
                    .cuts(new byte[] { (byte) (i + 1) }).build());
            playRepository.record(play(map.getId(), PlayEndType.completed).userId(i + 1L)
                    .endedAt(ENDED.minusSeconds(300)).build());
        }

        assertThat(playRepository.findPbCutsOfNearestPlayers(map.getId(), tech.getId(), 1L, 50, 10, WINDOW,
                PageRequest.of(0, 30))).containsExactly(new byte[] { 3 }, new byte[] { 2 });
    }

    @Test
    void othersOnlySeeThePlaysThatBecameAScore() {
        User player = User.builder().id(1L).name("player").country("ES").build();
        entityManager.persist(player);
        MapDifficulty first = difficulty("a", MapDifficultyStatus.RANKED);
        MapDifficulty second = difficulty("b", MapDifficultyStatus.RANKED);
        entityManager.persist(score(player, first, ENDED.minusSeconds(3)));
        entityManager.flush();
        playRepository.record(play(first.getId(), PlayEndType.completed).build());
        playRepository.record(play(first.getId(), PlayEndType.quit).endedAt(ENDED.minusSeconds(60)).build());
        playRepository.record(play(second.getId(), PlayEndType.failed).endedAt(ENDED.plusSeconds(1)).build());

        assertThat(endTypes(first.getId(), true)).containsExactly(PlayEndType.completed, PlayEndType.quit);
        assertThat(endTypes(null, true))
                .containsExactly(PlayEndType.failed, PlayEndType.completed, PlayEndType.quit);
        assertThat(endTypes(null, false)).containsExactly(PlayEndType.completed);
        assertThat(playRepository.findByUser(1L, null, List.of(PlayEndType.quit, PlayEndType.failed), true, WINDOW,
                PageRequest.of(0, 1)).getTotalElements()).isEqualTo(2);
        assertThat(playRepository.findByUser(1L, null, List.of(PlayEndType.quit), false, WINDOW,
                Pageable.unpaged())).isEmpty();
        assertThat(playRepository.findEndedBetween(1L, ENDED, ENDED.plusSeconds(1), WINDOW))
                .extracting(PlayView::getScored).containsExactlyInAnyOrder(true, false);
    }

    @Test
    void mapCountsItsPlaysByWhereTheyStopped() {
        entityManager.persist(User.builder().id(1L).name("player").country("ES").build());
        MapDifficulty map = difficulty("a", MapDifficultyStatus.RANKED);
        map.setMetadata(MapDifficultyMetadata.builder().duration(100).build());
        entityManager.flush();
        Instant now = Instant.now();
        playRepository.record(play(map.getId(), PlayEndType.completed).endedAt(now.minusSeconds(60)).build());
        playRepository.record(play(map.getId(), PlayEndType.quit).endedAt(now.minusSeconds(120)).build());
        playRepository.record(play(map.getId(), PlayEndType.quit).endedAt(now.minus(Duration.ofDays(3))).build());
        playRepository.record(play(map.getId(), PlayEndType.failed).endedAt(now.minus(Duration.ofDays(30)))
                .finishedTime(130f).build());
        playRepository.record(play(map.getId(), null).endedAt(now.minus(Duration.ofDays(31)))
                .finishedTime(null).build());

        assertThat(playRepository.countByMap(map.getId()))
                .extracting(PlayCount::getPosition, PlayCount::getEndType, PlayCount::getPlays, PlayCount::getLastDay,
                        PlayCount::getLastWeek)
                .containsExactlyInAnyOrder(tuple(44, PlayEndType.quit, 2L, 1L, 2L),
                        tuple(99, PlayEndType.failed, 1L, 0L, 0L), tuple(null, PlayEndType.completed, 1L, 1L, 1L),
                        tuple(null, null, 1L, 0L, 0L));
    }

    @Test
    void cyclesKnowTheLongestRunWithoutARestart() {
        entityManager.persist(User.builder().id(1L).name("player").country("ES").build());
        MapDifficulty map = difficulty("a", MapDifficultyStatus.RANKED);
        map.setMetadata(MapDifficultyMetadata.builder().duration(100).build());
        entityManager.flush();
        PlayEndType[] day = { PlayEndType.completed, PlayEndType.restarted, PlayEndType.completed, null,
                PlayEndType.completed, PlayEndType.quit };
        for (int i = 0; i < day.length; i++) {
            playRepository.record(play(map.getId(), day[i]).endedAt(ENDED.plusSeconds(i)).finishedTime(130f).build());
        }
        playRepository.record(play(map.getId(), PlayEndType.completed).endedAt(ENDED.minus(Duration.ofDays(2)))
                .finishedTime(40f).build());
        Instant until = ENDED.plusSeconds(60);

        assertThat(playRepository.findCycles(List.of(1L), null, until.minus(Duration.ofDays(30)), until, 86_400))
                .extracting(PlayCycle::getCompleted, PlayCycle::getInARow, PlayCycle::getSeconds)
                .containsExactlyInAnyOrder(tuple(3L, 2L, 600.0), tuple(1L, 1L, 40.0));
        assertThat(playRepository.findCycles(List.of(1L), UUID.randomUUID(), until.minus(Duration.ofDays(30)), until,
                86_400)).isEmpty();

        entityManager.persist(User.builder().id(2L).name("clanmate").country("ES").build());
        entityManager.flush();
        playRepository.record(play(map.getId(), PlayEndType.quit).userId(2L).endedAt(ENDED.plusMillis(500))
                .finishedTime(50f).build());
        assertThat(playRepository.findCycles(List.of(1L, 2L), null, until.minus(Duration.ofDays(1)), until, 86_400))
                .extracting(PlayCycle::getCompleted, PlayCycle::getInARow, PlayCycle::getSeconds)
                .containsExactly(tuple(3L, 2L, 650.0));
    }

    @Test
    void replayIsAttachedOnceToTheExactPlay() {
        entityManager.persist(User.builder().id(1L).name("player").country("ES").build());
        UUID difficultyId = difficulty("a", MapDifficultyStatus.RANKED).getId();
        entityManager.flush();
        Instant clamped = ENDED.plusNanos(123_600);
        playRepository.record(play(difficultyId, PlayEndType.completed).endedAt(clamped).build());
        UUID first = UUID.randomUUID();

        assertThat(playRepository.attachReplay(1L, clamped, first, 10)).isEqualTo(1);
        assertThat(playRepository.attachReplay(1L, clamped, UUID.randomUUID(), 20)).isZero();
        assertThat(playRepository.findById(new Play.Key(1L, clamped))).get()
                .extracting(Play::getReplayId, Play::getReplayBytes).containsExactly(first, 10);
    }

    @Test
    void scoreHasAReplayWhenItsPlayHasOne() {
        User player = User.builder().id(1L).name("player").country("ES").build();
        entityManager.persist(player);
        MapDifficulty map = difficulty("a", MapDifficultyStatus.RANKED);
        MapDifficulty otherMap = difficulty("b", MapDifficultyStatus.RANKED);
        Score replayed = score(player, map, ENDED.minusSeconds(3));
        Score withoutReplay = score(player, otherMap, ENDED);
        entityManager.persist(replayed);
        entityManager.persist(withoutReplay);
        entityManager.flush();
        playRepository.record(play(map.getId(), PlayEndType.completed).build());
        playRepository.record(play(otherMap.getId(), PlayEndType.completed).endedAt(ENDED.plusSeconds(1)).build());
        playRepository.attachReplay(1L, ENDED, UUID.randomUUID(), 10);

        assertThat(scoreRepository.findIdsWithReplay(List.of(replayed.getId(), withoutReplay.getId()), WINDOW))
                .containsExactly(replayed.getId());
    }

    @Test
    void missionsReadCompletedRankedPlaysAndNormalSpeedPbs() {
        User player = User.builder().id(1L).name("player").country("ES").build();
        entityManager.persist(player);
        MapDifficulty ranked = difficulty("a", MapDifficultyStatus.RANKED);
        MapDifficulty campaign = difficulty("b", MapDifficultyStatus.CAMPAIGN);
        Score improved = score(player, ranked, ENDED.minusSeconds(600));
        improved.setActive(false);
        entityManager.persist(improved);
        entityManager.persist(score(player, ranked, ENDED.minusSeconds(3)));
        MapDifficulty spedUp = difficulty("c", MapDifficultyStatus.RANKED);
        entityManager.persist(score(player, spedUp, ENDED.minusSeconds(7200)));
        entityManager.flush();
        UUID fasterSong = UUID.randomUUID();
        UUID superFast = UUID.randomUUID();
        playRepository.record(play(spedUp.getId(), PlayEndType.completed).endedAt(ENDED.minusSeconds(7200))
                .modifierIds(new UUID[] { superFast }).build());
        playRepository.record(play(ranked.getId(), PlayEndType.completed).cuts(new byte[] { 1 }).build());
        playRepository.record(play(ranked.getId(), PlayEndType.completed).endedAt(ENDED.minusSeconds(600))
                .cuts(new byte[] { 2 }).build());
        playRepository.record(play(ranked.getId(), PlayEndType.quit).endedAt(ENDED.minusSeconds(60)).build());
        playRepository.record(play(campaign.getId(), PlayEndType.completed).endedAt(ENDED.minusSeconds(90)).build());

        assertThat(playRepository.findRecentCuts(1L, null, ENDED.minusSeconds(3600), PageRequest.of(0, 5)))
                .containsExactly(new byte[] { 1 }, new byte[] { 2 });
        assertThat(playRepository.findRecentCuts(1L, null, ENDED.minusSeconds(100), PageRequest.of(0, 5))).hasSize(1);
        assertThat(playRepository.findRecentCuts(1L, UUID.randomUUID(), ENDED.minusSeconds(3600),
                PageRequest.of(0, 5))).isEmpty();
        assertThat(playRepository.findNormalSpeedPbTimes(1L, null, new UUID[] { fasterSong, superFast }, WINDOW,
                PageRequest.of(0, 5))).containsExactly(ENDED);
        assertThat(playRepository.findNormalSpeedPbTimes(1L, null, new UUID[0], WINDOW, PageRequest.of(0, 5)))
                .containsExactly(ENDED, ENDED.minusSeconds(7200));
    }

    @Test
    void worstSectionReadsOnePlayPerPlayer() {
        entityManager.persist(User.builder().id(1L).name("player").country("ES").build());
        entityManager.persist(User.builder().id(2L).name("other").country("ES").build());
        UUID map = difficulty("a", MapDifficultyStatus.RANKED).getId();
        entityManager.flush();
        playRepository.record(play(map, PlayEndType.completed).cuts(new byte[] { 1 }).build());
        playRepository.record(play(map, PlayEndType.completed).endedAt(ENDED.minusSeconds(60))
                .cuts(new byte[] { 2 }).build());
        playRepository.record(play(map, PlayEndType.quit).userId(2L).cuts(new byte[] { 3 }).build());
        playRepository.record(play(map, PlayEndType.completed).userId(2L).endedAt(ENDED.minusSeconds(60))
                .cuts(new byte[] { 4 }).build());

        assertThat(playRepository.findLatestCutsPerPlayer(map, 10))
                .containsExactly(new byte[] { 1 }, new byte[] { 4 });
        assertThat(playRepository.findLatestCutsPerPlayer(map, 1)).hasSize(1);
    }

    @Test
    void onlyPlayersWithARecentPlayCountAsRecording() {
        for (long id = 1; id <= 3; id++) {
            entityManager.persist(User.builder().id(id).name("player " + id).country("ES").build());
        }
        MapDifficulty map = difficulty("a", MapDifficultyStatus.RANKED);
        entityManager.flush();
        playRepository.record(play(map.getId(), PlayEndType.completed).build());
        playRepository.record(play(map.getId(), PlayEndType.quit).endedAt(ENDED.minusSeconds(60)).build());
        playRepository.record(play(map.getId(), PlayEndType.quit).userId(2L).endedAt(ENDED.minusSeconds(900)).build());
        playRepository.record(play(map.getId(), PlayEndType.quit).userId(3L).build());

        assertThat(playRepository.countPlayersSince(List.of(1L, 2L), ENDED.minusSeconds(600))).isEqualTo(1);
    }

    private List<PlayEndType> endTypes(UUID difficultyId, boolean everyPlay) {
        Page<PlayView> plays = playRepository.findByUser(1L, difficultyId, null, everyPlay, WINDOW,
                PageRequest.of(0, 1));
        return IntStream.range(0, plays.getTotalPages())
                .mapToObj(page -> playRepository.findByUser(1L, difficultyId, null, everyPlay, WINDOW,
                        PageRequest.of(page, 1)))
                .flatMap(Page::stream)
                .map(play -> play.getPlay().getEndType())
                .toList();
    }

    private static Score score(User player, MapDifficulty difficulty, Instant timeSet) {
        return Score.builder().user(player).mapDifficulty(difficulty).score(900_000).scoreNoMods(900_000).rank(1)
                .rankWhenSet(1).ap(500.0).weightedAp(500.0).timeSet(timeSet).active(true).build();
    }

    private static Play.PlayBuilder play(UUID difficultyId, PlayEndType endType) {
        return Play.builder().userId(1L).endedAt(ENDED).mapDifficultyId(difficultyId).endType(endType)
                .finishedTime(44.5f).modifierIds(new UUID[0]).cuts(new byte[] { 1, 2 }).bombHits(new byte[] { 3 });
    }

    private MapDifficulty difficulty(String hash, MapDifficultyStatus status) {
        Map map = Map.builder().songName(hash).songAuthor("x").songHash(hash).mapAuthor("x").build();
        entityManager.persist(map);
        MapDifficulty difficulty = MapDifficulty.builder().map(map).difficulty(Difficulty.HARD)
                .characteristic("Standard").status(status).maxScore(1_000_000).build();
        entityManager.persist(difficulty);
        return difficulty;
    }
}
