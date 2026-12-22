package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.accsaber.backend.exception.ForbiddenException;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.service.staff.JwtService;

class ReplayServiceTest {

    private static final long OWNER = 1;
    private static final Instant ENDED = Instant.parse("2026-12-17T15:40:02.120Z");
    private static final byte[] REPLAY = { 'A', 'C', 'R', 1, 7, 8 };

    private final PlayRepository playRepository = mock(PlayRepository.class);
    private final PlayQueryService playQueryService = mock(PlayQueryService.class);
    private final ReplayStore replayStore = mock(ReplayStore.class);
    private final User player = User.builder().id(OWNER).build();
    private final PlayerUserDetails principal = new PlayerUserDetails(player);
    private ReplayService service;

    @BeforeEach
    void setUp() {
        service = new ReplayService(playRepository, playQueryService, replayStore, 1000);
        played(null);
        when(playRepository.attachReplay(eq(OWNER), eq(ENDED), any(), anyInt())).thenReturn(1);
    }

    @Test
    void uploadIsAttachedUnderTheNameItWasStoredWith() throws IOException {
        store(REPLAY);

        ArgumentCaptor<UUID> id = ArgumentCaptor.forClass(UUID.class);
        verify(replayStore).write(id.capture(), eq(REPLAY));
        verify(playRepository).attachReplay(OWNER, ENDED, id.getValue(), REPLAY.length);
        verify(replayStore, never()).delete(any());
    }

    @Test
    void replaysOverThePlayersLimitAreDeleted() throws IOException {
        UUID oldest = UUID.randomUUID();
        when(playRepository.detachReplaysOver(eq(OWNER), eq(1000L), anyLong())).thenReturn(List.of(oldest));

        store(REPLAY);

        verify(replayStore).delete(oldest);
    }

    @Test
    void secondUploadOfTheSamePlayKeepsTheFirst() throws IOException {
        played(UUID.randomUUID());

        store(REPLAY);

        verify(replayStore, never()).write(any(), any());
    }

    @Test
    void uploadThatLosesTheRaceLeavesNoFileBehind() throws IOException {
        when(playRepository.attachReplay(eq(OWNER), eq(ENDED), any(), anyInt())).thenReturn(0);

        store(REPLAY);

        ArgumentCaptor<UUID> id = ArgumentCaptor.forClass(UUID.class);
        verify(replayStore).write(id.capture(), eq(REPLAY));
        verify(replayStore).delete(id.getValue());
    }

    @Test
    void onlyReplaysUpToTheLimitAreStored() throws IOException {
        assertThatThrownBy(() -> store(Arrays.copyOf(REPLAY, ReplayService.MAX_BYTES + 1)))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> store(new byte[] { 'A', 'C', 'R', 2, 7, 8 })).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> store(new byte[] { 'A', 'C', 'R' })).isInstanceOf(ValidationException.class);
        verify(replayStore, never()).write(any(), any());

        store(Arrays.copyOf(REPLAY, ReplayService.MAX_BYTES));
        verify(replayStore).write(any(), any());
    }

    @Test
    void websiteTokenCannotUploadAReplay() {
        PlayerUserDetails web = new PlayerUserDetails(player, null, null, JwtService.SCOPE_WEB);

        assertThatThrownBy(() -> service.store(web, ENDED, new ByteArrayInputStream(REPLAY)))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void replayWithoutAStoredPlayIsRefused() {
        when(playRepository.findById(new Play.Key(OWNER, ENDED))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> store(REPLAY)).isInstanceOf(ResourceNotFoundException.class);
    }

    private void played(UUID replayId) {
        when(playRepository.findById(new Play.Key(OWNER, ENDED))).thenReturn(Optional.of(
                Play.builder().userId(OWNER).endedAt(ENDED).replayId(replayId).build()));
    }

    private void store(byte[] replay) throws IOException {
        service.store(principal, ENDED, new ByteArrayInputStream(replay));
    }
}
