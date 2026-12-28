package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.score.PlayFilter;
import com.accsaber.backend.model.dto.response.score.PlayResponse;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.model.entity.user.UserSettingKey;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.repository.score.PlayRepository.PlayView;
import com.accsaber.backend.service.infra.ModifierService;
import com.accsaber.backend.service.map.NoteLayoutService;
import com.accsaber.backend.service.player.DuplicateUserService;
import com.accsaber.backend.service.player.UserRelationService;
import com.accsaber.backend.util.Chart;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.Deflate;
import com.accsaber.backend.util.NoteLayouts;
import com.accsaber.backend.util.Tempo;

class PlayQueryServiceTest {

    private static final long OWNER = 1;
    private static final long VIEWER = 2;
    private static final Instant ENDED = Instant.parse("2026-12-17T15:40:02.120Z");
    private static final UUID DIFFICULTY_ID = UUID.randomUUID();
    private static final UUID REPLAY_ID = UUID.randomUUID();

    private final PlayRepository playRepository = mock(PlayRepository.class);
    private final NoteLayoutService noteLayoutService = mock(NoteLayoutService.class);
    private final DuplicateUserService duplicateUserService = mock(DuplicateUserService.class);
    private final UserRelationService userRelationService = mock(UserRelationService.class);
    private final PlayQueryService service = new PlayQueryService(playRepository, noteLayoutService,
            duplicateUserService, userRelationService, mock(ModifierService.class));

    @BeforeEach
    void setUp() {
        when(duplicateUserService.resolvePrimaryUserId(OWNER)).thenReturn(OWNER);
        Chart chart = new Chart(List.of(new ChartNote(1, 1, 0, 0, 1)), Tempo.of(120, Stream.empty()));
        when(noteLayoutService.findCharts(List.of(DIFFICULTY_ID))).thenReturn(Map.of(DIFFICULTY_ID, chart));
        when(noteLayoutService.findChart(DIFFICULTY_ID)).thenReturn(Optional.of(chart));
    }

    @Test
    void privateQuitAndItsReplayLookLikeTheyDoNotExist() {
        ended(play(ENDED, false));

        assertThatThrownBy(() -> service.findDetail(OWNER, ENDED, VIEWER))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.findNotes(OWNER, ENDED, VIEWER))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.findReplayId(OWNER, ENDED, VIEWER))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.findPlayed(OWNER, ENDED, VIEWER))
                .isInstanceOf(ResourceNotFoundException.class);

        when(userRelationService.canView(VIEWER, OWNER, UserSettingKey.PRIVACY_PLAYS_VISIBILITY)).thenReturn(true);
        assertThat(service.findDetail(OWNER, ENDED, VIEWER).play().endedAt()).isEqualTo(ENDED);
        assertThat(service.findNotes(OWNER, ENDED, VIEWER)).hasSize(1);
        assertThat(service.findReplayId(OWNER, ENDED, VIEWER)).contains(REPLAY_ID);
    }

    @Test
    void scoreOpensThePlayThatEndedClosestToIt() {
        ended(play(ENDED.minusSeconds(7), true), play(ENDED.plusSeconds(2), true));

        assertThat(service.findDetail(OWNER, ENDED, null).play().endedAt()).isEqualTo(ENDED.plusSeconds(2));
    }

    @Test
    void attemptsOfAMapAreFilteredAndSortedByWhatTheNotesSay() {
        Instant low = ENDED;
        Instant restart = ENDED.minusSeconds(1);
        Instant miss = ENDED.minusSeconds(2);
        Instant perfect = ENDED.minusSeconds(3);
        Instant middle = ENDED.minusSeconds(4);
        when(playRepository.findByUser(OWNER, DIFFICULTY_ID, null, false,
                ScoreService.PLAY_MATCH_WINDOW.toSeconds(), Pageable.unpaged()))
                .thenReturn(new PageImpl<>(List.of(play(low, PlayEndType.completed, true, 0, 0, 0),
                        play(restart, PlayEndType.restarted, true, 15, 0, 0),
                        play(miss, PlayEndType.completed, true, 241),
                        play(perfect, PlayEndType.completed, true, 15, 0, 0),
                        play(middle, PlayEndType.completed, true, 5, 0, 0))));
        Pageable newest = PageRequest.of(0, 20);

        assertThat(find(new PlayFilter(null, true, null, null), newest)).containsExactly(low, perfect, middle);
        assertThat(find(new PlayFilter(null, false, 0.9, null), newest)).containsExactly(perfect, middle);
        assertThat(find(new PlayFilter(null, false, 0.5, 0.9), newest)).containsExactly(low);
        PlayFilter everything = new PlayFilter(null, false, null, null);
        assertThat(find(everything, PageRequest.of(0, 20, Sort.by("accuracy").descending())))
                .containsExactly(perfect, middle, low, miss, restart);
        assertThat(find(everything, PageRequest.of(1, 2, Sort.by("accuracy")))).containsExactly(middle, perfect);
    }

    @Test
    void otherMapsBringOnlyTheirNewestPlay() {
        ended(play(ENDED, true));
        when(playRepository.findOnOtherMapsBefore(any(), any(), any(), anyBoolean(), anyLong(), any()))
                .thenReturn(List.of(play(ENDED.minusSeconds(100), PlayEndType.completed, true, 14, 0, 0).getPlay(),
                        play(ENDED.minusSeconds(200), PlayEndType.completed, true, 9, 0, 0).getPlay()));

        assertThat(service.findPlayedNotes(OWNER, ENDED, VIEWER).otherMaps()).singleElement()
                .satisfies(notes -> assertThat(notes).singleElement()
                        .satisfies(note -> assertThat(note.center()).isEqualTo(14)));
    }

    @Test
    void accuracyNeedsAMap() {
        assertThatThrownBy(() -> service.findByUser(OWNER, null, new PlayFilter(null, false, 0.9, null), null,
                PageRequest.of(0, 20))).isInstanceOf(ValidationException.class);
    }

    private List<Instant> find(PlayFilter filter, Pageable pageable) {
        return service.findByUser(OWNER, DIFFICULTY_ID, filter, null, pageable).map(PlayResponse::endedAt).toList();
    }

    private void ended(PlayView... plays) {
        when(playRepository.findEndedBetween(any(), any(), any(), anyLong())).thenReturn(List.of(plays));
    }

    private static PlayView play(Instant endedAt, boolean scored) {
        return play(endedAt, null, scored, 15, 0, 0);
    }

    private static PlayView play(Instant endedAt, PlayEndType endType, boolean scored, int... cuts) {
        byte[] columns = new byte[cuts.length];
        IntStream.range(0, cuts.length).forEach(i -> columns[i] = (byte) cuts[i]);
        return new PlayMapperTest.View(Play.builder().userId(OWNER).endedAt(endedAt).mapDifficultyId(DIFFICULTY_ID)
                .endType(endType).modifierIds(new UUID[0]).cuts(Deflate.compress(columns))
                .bombHits(NoteLayouts.encode(List.of())).replayId(REPLAY_ID).build(),
                MapDifficulty.builder().map(new com.accsaber.backend.model.entity.map.Map()).maxScore(115).build(),
                scored);
    }
}
