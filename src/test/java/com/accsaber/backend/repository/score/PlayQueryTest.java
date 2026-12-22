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

import com.accsaber.backend.PostgresQueryTest;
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
import com.accsaber.backend.repository.map.MapNoteLayoutRepository;
import com.accsaber.backend.repository.score.PlayRepository.PlayCount;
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
    private MapNoteLayoutRepository layoutRepository;

    @Test
    void retriedPlayIsStoredOnce() {
        entityManager.persist(User.builder().id(1L).name("player").country("ES").build());
        UUID difficultyId = difficulty("a", MapDifficultyStatus.RANKED).getId();
        entityManager.flush();
        UUID[] modifiers = { UUID.randomUUID(), UUID.randomUUID() };

        playRepository.record(play(difficultyId, PlayEndType.restarted).swings(new byte[] { 5 })
                .wallHits(new byte[] { 4 }).pauses(1).modifierIds(modifiers).build());
        playRepository.record(play(difficultyId, PlayEndType.completed).build());

        assertThat(playRepository.findAll()).singleElement().usingRecursiveComparison().isEqualTo(
                play(difficultyId, PlayEndType.restarted).swings(new byte[] { 5 }).wallHits(new byte[] { 4 }).pauses(1)
                        .modifierIds(modifiers).build());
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
        layoutRepository.save(new MapNoteLayout(done.getId(), new byte[] { 1 }, new byte[0]));
        layoutRepository.save(new MapNoteLayout(withoutTempo.getId(), new byte[] { 1 }, null));
        entityManager.flush();

        assertThat(layoutRepository.findSomeWithIncompleteLayout())
                .containsExactlyInAnyOrder(ranked, campaign, withoutTempo);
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
    void oldestReplaysOverTheLimitAreDetachedAndABestScoreKeepsItsOwn() {
        User player = User.builder().id(1L).name("player").country("ES").build();
        entityManager.persist(player);
        entityManager.persist(User.builder().id(2L).name("other").country("ES").build());
        MapDifficulty map = difficulty("a", MapDifficultyStatus.RANKED);
        Score best = score(player, map, ENDED.minus(Duration.ofDays(90)).plusSeconds(3));
        entityManager.persist(best);
        entityManager.flush();
        UUID bestReplay = replay(1L, map, Duration.ofDays(90), 1000);
        UUID older = replay(1L, map, Duration.ofDays(2), 60);
        UUID newest = replay(1L, map, Duration.ofDays(1), 60);
        UUID someoneElses = replay(2L, map, Duration.ofDays(3), 1000);

        assertThat(playRepository.detachReplaysOver(1L, 100, WINDOW)).containsExactly(older);
        assertThat(playRepository.detachReplaysOver(1L, 100, WINDOW)).isEmpty();
        assertThat(playRepository.findAll()).extracting(Play::getReplayId)
                .containsExactlyInAnyOrder(bestReplay, newest, someoneElses, null);

        best.setActive(false);
        entityManager.flush();
        assertThat(playRepository.detachReplaysOver(1L, 100, WINDOW)).containsExactly(bestReplay);
    }

    private UUID replay(Long userId, MapDifficulty map, Duration age, int bytes) {
        UUID id = UUID.randomUUID();
        Instant endedAt = ENDED.minus(age);
        playRepository.record(play(map.getId(), PlayEndType.completed).userId(userId).endedAt(endedAt).build());
        playRepository.attachReplay(userId, endedAt, id, bytes);
        return id;
    }

    private List<PlayEndType> endTypes(UUID difficultyId, boolean everyPlay) {
        Page<PlayView> plays = playRepository.findByUser(1L, difficultyId, everyPlay, WINDOW, PageRequest.of(0, 1));
        return IntStream.range(0, plays.getTotalPages())
                .mapToObj(page -> playRepository.findByUser(1L, difficultyId, everyPlay, WINDOW,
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
