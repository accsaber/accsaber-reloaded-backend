package com.accsaber.backend.repository.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.map.MapNoteLayout;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.map.MapNoteLayoutRepository;

import jakarta.persistence.EntityManager;

class PlayQueryTest extends PostgresQueryTest {

    private static final Instant ENDED = Instant.parse("2026-12-17T15:40:02.120Z");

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

        playRepository.record(play(difficultyId, PlayEndType.restarted).wallHits(new byte[] { 4 }).pauses(1)
                .modifierIds(modifiers).build());
        playRepository.record(play(difficultyId, PlayEndType.completed).build());

        assertThat(playRepository.findAll()).singleElement().usingRecursiveComparison().isEqualTo(
                play(difficultyId, PlayEndType.restarted).wallHits(new byte[] { 4 }).pauses(1).modifierIds(modifiers)
                        .build());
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
        layoutRepository.save(new MapNoteLayout(done.getId(), new byte[] { 1 }));
        entityManager.flush();

        assertThat(layoutRepository.findSomeWithoutLayout()).containsExactlyInAnyOrder(ranked, campaign);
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
