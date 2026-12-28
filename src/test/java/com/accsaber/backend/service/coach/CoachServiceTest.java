package com.accsaber.backend.service.coach;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ForbiddenException;
import com.accsaber.backend.exception.UnauthorizedException;
import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.response.common.MapDifficultyRef;
import com.accsaber.backend.model.dto.response.score.CoachingResponse.Finding;
import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;
import com.accsaber.backend.model.dto.response.score.PlayResponse;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.staff.StaffRole;
import com.accsaber.backend.model.entity.staff.StaffUser;
import com.accsaber.backend.model.entity.staff.StaffUserStatus;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.repository.staff.StaffUserRepository;
import com.accsaber.backend.repository.user.UserCategorySkillRepository;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.security.StaffUserDetails;
import com.accsaber.backend.service.map.NoteDifficultyService;
import com.accsaber.backend.service.player.DuplicateUserService;
import com.accsaber.backend.service.score.NoteMotion;
import com.accsaber.backend.service.score.PlayQueryService;
import com.accsaber.backend.service.score.PlayQueryService.PlayedNotes;
import com.accsaber.backend.service.score.ReplayService;
import com.accsaber.backend.service.supporter.SupporterService;

class CoachServiceTest {

    private static final long VIEWER = 2;
    private static final Instant ENDED = Instant.parse("2026-12-17T15:40:02.120Z");

    private final PlayQueryService playQueryService = mock(PlayQueryService.class);
    private final ReplayService replayService = mock(ReplayService.class);
    private final SupporterService supporterService = mock(SupporterService.class);
    private final StaffUserRepository staffUserRepository = mock(StaffUserRepository.class);
    private final DuplicateUserService duplicateUserService = mock(DuplicateUserService.class);
    private final CoachService service = new CoachService(playQueryService, replayService,
            mock(NoteDifficultyService.class),
            mock(PlayRepository.class), mock(UserCategorySkillRepository.class), duplicateUserService,
            supporterService, staffUserRepository);

    @Test
    void othersAreTurnedAwayBeforeThePlayIsRead() {
        assertThatThrownBy(() -> service.coach(1L, ENDED, null)).isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.coach(1L, ENDED, player())).isInstanceOf(ForbiddenException.class);

        verifyNoInteractions(playQueryService);
    }

    @Test
    void supportersAndAnyStaffGetIn() {
        when(playQueryService.findPlayedNotes(any(), any(), any())).thenReturn(played(1.0));

        when(supporterService.isActiveSupporter(VIEWER)).thenReturn(true);
        assertThat(service.coach(1L, ENDED, player()).sections()).hasSize(1);

        when(supporterService.isActiveSupporter(VIEWER)).thenReturn(false);
        when(staffUserRepository.findByUserIdAndStatusAndActiveTrue(VIEWER, StaffUserStatus.ACCEPTED))
                .thenReturn(List.of(new StaffUser()));
        assertThat(service.coach(1L, ENDED, player()).sections()).hasSize(1);

        assertThat(service.coach(1L, ENDED, login(new StaffUserDetails(
                StaffUser.builder().role(StaffRole.CREATIVE).build()))).sections()).hasSize(1);
    }

    @Test
    void adminsReadItAsThePlayerEvenWhenTheyAreNotASupporter() {
        when(duplicateUserService.resolvePrimaryUserId(1L)).thenReturn(9L);
        when(playQueryService.findPlayedNotes(9L, ENDED, 9L)).thenReturn(played(1.0));

        assertThat(service.coachAsPlayer(1L, ENDED).sections()).hasSize(1);
    }

    @Test
    void leftHandedPlayerHearsAboutTheHandThatHeldTheSaber() {
        List<PlayNoteResponse> notes = IntStream.range(0, 40)
                .mapToObj(i -> CoachNotes.hit(i, 1, 2, 1, i % 2, 13, i % 2 == 0 ? 30 : -30, 0, 0)).toList();
        double[] unknown = new double[40];
        Arrays.fill(unknown, Double.NaN);
        when(supporterService.isActiveSupporter(VIEWER)).thenReturn(true);
        when(playQueryService.findPlayedNotes(any(), any(), any())).thenReturn(playedWith(notes));
        when(replayService.measure(any()))
                .thenReturn(Optional.of(new NoteMotion(unknown, unknown, unknown, unknown, true)));

        assertThat(service.coach(1L, ENDED, player()).findings()).extracting(Finding::text)
                .contains("Your left hand is cutting 30 mm too far left on ups and downs.");
    }

    @Test
    void mapWithoutItsTempoHasToWait() {
        when(supporterService.isActiveSupporter(VIEWER)).thenReturn(true);
        when(playQueryService.findPlayedNotes(any(), any(), any())).thenReturn(played(null));

        assertThatThrownBy(() -> service.coach(1L, ENDED, player())).isInstanceOf(ConflictException.class);
    }

    private static PlayedNotes played(Double time) {
        return playedWith(List.of(new PlayNoteResponse(1, time, 1, 2, 1, 1, ScoreType.normal, 70, 10, 30, null)));
    }

    private static PlayedNotes playedWith(List<PlayNoteResponse> notes) {
        return new PlayedNotes(PlayResponse.builder()
                .map(MapDifficultyRef.of(MapDifficulty.builder().map(new Map()).build())).build(), "tech_acc",
                notes, null, null, List.of());
    }

    private static Authentication player() {
        return login(new PlayerUserDetails(User.builder().id(VIEWER).build()));
    }

    private static Authentication login(Object principal) {
        return new TestingAuthenticationToken(principal, null);
    }
}
