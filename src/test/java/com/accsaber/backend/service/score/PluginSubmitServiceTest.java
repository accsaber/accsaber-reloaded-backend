package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ForbiddenException;
import com.accsaber.backend.exception.TooManyRequestsException;
import com.accsaber.backend.exception.UnauthorizedException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.score.PluginNote;
import com.accsaber.backend.model.dto.request.score.PluginNote.CutInfo;
import com.accsaber.backend.model.dto.request.score.PluginNote.Hand;
import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.request.score.PluginSubmitRequest;
import com.accsaber.backend.model.dto.request.score.SubmitScoreRequest;
import com.accsaber.backend.model.dto.response.score.ScoreResponse;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.event.PlaySubmittedEvent;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.service.infra.ModifierCacheService;
import com.accsaber.backend.service.map.NoteLayoutService;
import com.accsaber.backend.service.score.PluginSubmitService.Submission;
import com.accsaber.backend.service.staff.JwtService;
import com.accsaber.backend.util.ChartNote;

@ExtendWith(MockitoExtension.class)
class PluginSubmitServiceTest {

    private static final int NOTES_IN_MAP = 100;
    private static final UUID DIFFICULTY_ID = UUID.randomUUID();
    private static final Instant ENDED = Instant.parse("2026-12-17T15:40:02.120Z");

    @Mock
    private ScoreService scoreService;
    @Mock
    private NoteLayoutService noteLayoutService;
    @Mock
    private PlayRepository playRepository;
    @Mock
    private ModifierCacheService modifierCacheService;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    private final User player = User.builder().id(76561198000000001L).name("TestPlayer").active(true).build();
    private final PlayerUserDetails principal = new PlayerUserDetails(player);
    private PluginSubmitService service;

    @BeforeEach
    void setUp() {
        service = new PluginSubmitService(scoreService, noteLayoutService, playRepository, modifierCacheService,
                new SubmitNonceService(), new SubmitRateLimitService(), new ShortPlayRateLimitService(), eventPublisher);
        lenient().when(scoreService.submitPlayer(any()))
                .thenReturn(Optional.of(ScoreResponse.builder().build()));
        lenient().when(playRepository.record(any())).thenReturn(1);
        lenient().when(noteLayoutService.find(DIFFICULTY_ID)).thenReturn(Optional.of(
                IntStream.range(0, NOTES_IN_MAP).mapToObj(beat -> new ChartNote(beat, 1, 0, 0, 1)).toList()));
    }

    private static PluginSubmitRequest withoutNotes() {
        PluginSubmitRequest request = new PluginSubmitRequest();
        request.setNonce(UUID.randomUUID().toString());
        request.setMapDifficultyId(DIFFICULTY_ID);
        request.setScore(900_000);
        request.setScoreNoMods(900_000);
        request.setTimeSet(Instant.now());
        return request;
    }

    private static PluginSubmitRequest withNotes(int played, PlayEndType endType) {
        PluginSubmitRequest request = withoutNotes();
        request.setTimeSet(ENDED);
        request.setEndType(endType);
        request.setNoteInfo(IntStream.range(0, played)
                .mapToObj(beat -> note(ScoreType.normal, 115, beat, 1))
                .toList());
        return request;
    }

    private static PluginNote note(ScoreType type, int maxScore, float beat, int posX) {
        return new PluginNote(type, Hand.left, maxScore,
                new CutInfo(70, 70, 15, 30, 30, null, null, null, null, null, null), beat, posX, 0);
    }

    private SubmitScoreRequest submitted() {
        ArgumentCaptor<SubmitScoreRequest> captor = ArgumentCaptor.forClass(SubmitScoreRequest.class);
        verify(scoreService).submitPlayer(captor.capture());
        return captor.getValue();
    }

    private Play recorded() {
        ArgumentCaptor<Play> captor = ArgumentCaptor.forClass(Play.class);
        verify(playRepository).record(captor.capture());
        return captor.getValue();
    }

    @Test
    void playUnder75PercentIsRecordedAndNeverScored() {
        Submission submission = service.submit(withNotes(74, PlayEndType.restarted), principal);

        assertThat(submission.score()).isEmpty();
        assertThat(submission.replayFor()).contains(ENDED);

        assertThat(recorded().getEndType()).isEqualTo(PlayEndType.restarted);
        verify(scoreService, never()).submitPlayer(any());
    }

    @Test
    void shortPlayKeepsWhatOnlyAScoreWouldHaveHad() {
        UUID fasterSong = UUID.randomUUID();
        when(modifierCacheService.getModifierCodeToId()).thenReturn(Map.of("FS", fasterSong));
        PluginSubmitRequest request = withNotes(40, PlayEndType.quit);
        request.setModifierCodes(List.of("FS"));
        request.setPauses(1);
        request.setFinishedTime(44.5f);

        service.submit(request, principal);

        assertThat(recorded()).usingRecursiveComparison().ignoringFields("cuts", "bombHits").isEqualTo(Play.builder()
                .userId(player.getId()).endedAt(ENDED).mapDifficultyId(DIFFICULTY_ID).endType(PlayEndType.quit)
                .pauses(1).finishedTime(44.5f).modifierIds(new UUID[] { fasterSong }).build());
    }

    @Test
    void playAt75PercentIsRecordedAndScored() {
        Submission submission = service.submit(withNotes(75, PlayEndType.quit), principal);

        assertThat(submission.score()).isPresent();
        assertThat(submission.replayFor()).contains(ENDED);

        assertThat(recorded().getEndType()).isEqualTo(PlayEndType.quit);
        verify(scoreService).submitPlayer(any());
    }

    @ParameterizedTest
    @CsvSource({ "74, false", "100, true" })
    void everyRecordedPlayIsAnnouncedWithWhetherItWasAPb(int played, boolean pb) {
        lenient().when(scoreService.submitPlayer(any()))
                .thenReturn(Optional.of(ScoreResponse.builder().active(true).build()));

        service.submit(withNotes(played, PlayEndType.completed), principal);

        Play play = recorded();
        verify(eventPublisher).publishEvent(new PlaySubmittedEvent(play, pb));
    }

    @Test
    void aResentPlayIsOnlyAnnouncedOnce() {
        when(playRepository.record(any())).thenReturn(1, 0);

        service.submit(withNotes(40, PlayEndType.quit), principal);
        service.submit(withNotes(40, PlayEndType.quit), principal);

        verify(eventPublisher, times(1)).publishEvent(any(PlaySubmittedEvent.class));
    }

    @Test
    void playIsKeptWhenItsScoreIsRefused() {
        when(scoreService.submitPlayer(any())).thenThrow(new ValidationException("no campaign"));

        assertThatThrownBy(() -> service.submit(withNotes(100, PlayEndType.completed), principal))
                .isInstanceOf(ValidationException.class);
        assertThat(recorded().getEndType()).isEqualTo(PlayEndType.completed);
    }

    @Test
    void shortPlaysDoNotUseUpTheScoreCooldown() {
        service.submit(withNotes(10, PlayEndType.restarted), principal);
        service.submit(withNotes(20, PlayEndType.quit), principal);

        assertThat(service.submit(withNotes(100, PlayEndType.completed), principal).score()).isPresent();
    }

    @Test
    void shortPlaysPastTheLimitAreNotStored() {
        IntStream.range(0, 60).forEach(i -> service.submit(withNotes(1, PlayEndType.restarted), principal));

        assertThatThrownBy(() -> service.submit(withNotes(1, PlayEndType.restarted), principal))
                .isInstanceOf(TooManyRequestsException.class);
        verify(playRepository, times(60)).record(any());
        assertThat(service.submit(withNotes(100, PlayEndType.completed), principal).score()).isPresent();
    }

    @Test
    void chainLinksAndBombsDoNotCountTowardsThe75Percent() {
        PluginSubmitRequest request = withNotes(74, PlayEndType.quit);
        request.setNoteInfo(Stream.concat(request.getNoteInfo().stream(),
                Stream.of(note(ScoreType.normal, 20, 3, 1), note(ScoreType.bomb, 0, 4, 2),
                        note(ScoreType.miss, 0, 5, 2))).toList());

        assertThat(service.submit(request, principal).score()).isEmpty();
        assertThat(recorded().getEndType()).isEqualTo(PlayEndType.quit);
    }

    @Test
    void brokenNotesAreDroppedAndTheScoreIsKept() {
        PluginSubmitRequest request = withNotes(98, PlayEndType.completed);
        request.setNoteInfo(Stream.concat(request.getNoteInfo().stream(), Stream.of(null, new PluginNote(
                ScoreType.normal, Hand.left, 115,
                new CutInfo(null, null, null, null, null, null, null, null, null, null, null), 98f, 1, 0))).toList());

        assertThat(service.submit(request, principal).score()).isPresent();
        verify(playRepository, never()).record(any());
    }

    @Test
    void notesThatDoNotFitTheMapAreDroppedAndTheScoreIsKept() {
        PluginSubmitRequest request = withNotes(100, PlayEndType.completed);
        request.setNoteInfo(IntStream.range(0, 100)
                .mapToObj(beat -> note(ScoreType.normal, 115, beat, 3)).toList());

        Submission submission = service.submit(request, principal);

        assertThat(submission.score()).isPresent();
        assertThat(submission.replayFor()).isEmpty();
        verify(playRepository, never()).record(any());
    }

    @ParameterizedTest
    @CsvSource({ "74, 0", "75, 1" })
    void mapWithoutALayoutUsesThePluginsNoteCount(int played, int scores) {
        when(noteLayoutService.find(DIFFICULTY_ID)).thenReturn(Optional.empty());
        PluginSubmitRequest request = withNotes(played, PlayEndType.quit);
        request.setTotalNotes(NOTES_IN_MAP);

        service.submit(request, principal);

        verify(scoreService, times(scores)).submitPlayer(any());
        verify(playRepository, never()).record(any());
    }

    @Test
    void pluginThatSendsAnEmptyNoteListIsScoredAsBefore() {
        PluginSubmitRequest request = withoutNotes();
        request.setNoteInfo(List.of());
        request.setTotalNotes(NOTES_IN_MAP);

        assertThat(service.submit(request, principal).score()).isPresent();
        assertThat(submitted().getUserId()).isEqualTo(player.getId());
    }

    @Test
    void rejectsWhenPrincipalIsNull() {
        assertThatThrownBy(() -> service.submit(withoutNotes(), null)).isInstanceOf(UnauthorizedException.class);
        verify(scoreService, never()).submitPlayer(any());
    }

    @Test
    void rejectsWebScopeToken() {
        PlayerUserDetails web = new PlayerUserDetails(player, null, null, JwtService.SCOPE_WEB);

        assertThatThrownBy(() -> service.submit(withoutNotes(), web)).isInstanceOf(ForbiddenException.class);
        verify(scoreService, never()).submitPlayer(any());
    }

    @Test
    void forwardsBannedModifier_soCampaignRoutingCanDecide() {
        UUID noFail = UUID.randomUUID();
        UUID noObstacles = UUID.randomUUID();
        when(modifierCacheService.getModifierCodeToId()).thenReturn(Map.of("NF", noFail, "NO", noObstacles));
        PluginSubmitRequest request = withoutNotes();
        request.setModifierCodes(List.of("NF", "NO"));

        service.submit(request, principal);

        assertThat(submitted().getModifierIds()).containsExactlyInAnyOrder(noFail, noObstacles);
    }

    @Test
    void rejectsDuplicateNonce() {
        PluginSubmitRequest request = withoutNotes();
        service.submit(request, principal);

        assertThatThrownBy(() -> service.submit(request, principal))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("nonce");
    }

    @Test
    void rejectsSecondScoreWithinTheCooldown() {
        service.submit(withoutNotes(), principal);

        assertThatThrownBy(() -> service.submit(withoutNotes(), principal))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessageContaining("60s");
    }

    @Test
    void futureTimeSetIsClampedToNowAndTheReplayIsAskedForThatTime() {
        PluginSubmitRequest request = withNotes(100, PlayEndType.completed);
        request.setTimeSet(Instant.now().plusSeconds(86_400));

        Submission submission = service.submit(request, principal);

        assertThat(submitted().getTimeSet()).isBeforeOrEqualTo(Instant.now());
        assertThat(submission.replayFor()).contains(recorded().getEndedAt());
    }

    @Test
    void pastTimeSetFromAnOfflineQueueIsKept() {
        PluginSubmitRequest request = withoutNotes();
        Instant queued = Instant.now().minusSeconds(7 * 86_400);
        request.setTimeSet(queued);

        service.submit(request, principal);

        assertThat(submitted().getTimeSet()).isEqualTo(queued);
    }
}
