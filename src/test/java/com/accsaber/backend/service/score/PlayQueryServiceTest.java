package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.score.Play;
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
        when(noteLayoutService.findCharts(List.of(DIFFICULTY_ID))).thenReturn(Map.of(DIFFICULTY_ID,
                new Chart(List.of(new ChartNote(1, 1, 0, 0, 1)), Tempo.of(120, Stream.empty()))));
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

    private void ended(PlayView... plays) {
        when(playRepository.findEndedBetween(any(), any(), any(), anyLong())).thenReturn(List.of(plays));
    }

    private static PlayView play(Instant endedAt, boolean scored) {
        return new PlayMapperTest.View(Play.builder().userId(OWNER).endedAt(endedAt).mapDifficultyId(DIFFICULTY_ID)
                .modifierIds(new UUID[0]).cuts(Deflate.compress(new byte[] { 15, 0, 0 }))
                .bombHits(NoteLayouts.encode(List.of())).replayId(REPLAY_ID).build(),
                MapDifficulty.builder().map(new com.accsaber.backend.model.entity.map.Map()).maxScore(115).build(),
                scored);
    }
}
