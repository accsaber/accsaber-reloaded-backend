package com.accsaber.backend.service.score;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.exception.TooManyRequestsException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.security.PlayerUserDetails;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ReplayService {

    static final int MAX_BYTES = 4 * 1024 * 1024;

    private final PlayRepository playRepository;
    private final PlayQueryService playQueryService;
    private final ReplayStore replayStore;
    private final ReplayRateLimitService rateLimitService;

    public void store(PlayerUserDetails principal, Instant endedAt, InputStream body) throws IOException {
        Long userId = PlayerUserDetails.requireGameSession(principal).getUserId();
        Play play = playRepository.findById(new Play.Key(userId, endedAt))
                .orElseThrow(() -> new ResourceNotFoundException("Play", endedAt));
        if (play.getReplayId() == null) {
            byte[] replay = readReplay(body);
            if (!rateLimitService.tryAcquire(userId, replay.length)) {
                throw new TooManyRequestsException("Too many replays today; try again tomorrow");
            }
            attach(play, replay);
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
        if (!ReplayFormat.isValid(replay)) {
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
