package com.accsaber.backend.service.score;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.security.PlayerUserDetails;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ReplayService {

    static final int MAX_BYTES = 512 * 1024;
    private static final byte[] HEADER = { 'A', 'C', 'R', 1 };

    private final PlayRepository playRepository;
    private final PlayQueryService playQueryService;
    private final ReplayStore replayStore;

    @Value("${accsaber.replays.max-bytes-per-player}")
    private final long maxBytesPerPlayer;

    public void store(PlayerUserDetails principal, Instant endedAt, InputStream body) throws IOException {
        Long userId = PlayerUserDetails.requireGameSession(principal).getUserId();
        Play play = playRepository.findById(new Play.Key(userId, endedAt))
                .orElseThrow(() -> new ResourceNotFoundException("Play", endedAt));
        if (play.getReplayId() == null) {
            attach(play, readReplay(body));
            playRepository.detachReplaysOver(userId, maxBytesPerPlayer, ScoreService.PLAY_MATCH_WINDOW.toSeconds())
                    .forEach(replayStore::delete);
        }
    }

    public byte[] read(Long userId, Instant endedAt, Long viewerUserId) {
        return playQueryService.findReplayId(userId, endedAt, viewerUserId)
                .flatMap(replayStore::read)
                .orElseThrow(() -> new ResourceNotFoundException("Replay", endedAt));
    }

    private static byte[] readReplay(InputStream body) throws IOException {
        byte[] replay = body.readNBytes(MAX_BYTES + 1);
        if (replay.length > MAX_BYTES) {
            throw new ValidationException("replay", "is over " + MAX_BYTES + " bytes");
        }
        if (replay.length <= HEADER.length || !Arrays.equals(replay, 0, HEADER.length, HEADER, 0, HEADER.length)) {
            throw new ValidationException("replay", "is not an AccSaber replay");
        }
        return replay;
    }

    private void attach(Play play, byte[] replay) {
        UUID id = UUID.randomUUID();
        boolean attached = false;
        try {
            replayStore.write(id, replay);
            attached = playRepository.attachReplay(play.getUserId(), play.getEndedAt(), id, replay.length) == 1;
        } finally {
            if (!attached) {
                replayStore.delete(id);
            }
        }
    }
}
