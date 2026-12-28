package com.accsaber.backend.service.score;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.exception.TooManyRequestsException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.repository.map.MapDifficultyComplexityEstimateRepository;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.service.score.PlayQueryService.PlayedChart;
import com.accsaber.backend.service.score.PlayQueryService.PlayedNotes;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ReplayService {

    static final int MAX_BYTES = 4 * 1024 * 1024;

    private final PlayRepository playRepository;
    private final PlayQueryService playQueryService;
    private final ReplayStore replayStore;
    private final ReplayRateLimitService rateLimitService;
    private final UserRepository userRepository;
    private final MapDifficultyComplexityEstimateRepository estimateRepository;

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
        return load(playQueryService.findReplayId(userId, endedAt, viewerUserId), endedAt);
    }

    public byte[] readAs(ReplayFile file, Long userId, Instant endedAt, Long viewerUserId) {
        PlayedChart played = playQueryService.findPlayed(userId, endedAt, viewerUserId);
        Play play = played.view().getPlay();
        ReplayMotion motion = ReplayFormat.read(load(Optional.ofNullable(play.getReplayId()), endedAt))
                .orElseThrow(() -> new ResourceNotFoundException("Replay", endedAt));
        String playerName = userRepository.requireActive(play.getUserId()).getName();
        return file.write(PlayRecording.of(played, playerName, motion));
    }

    public Optional<NoteMotion> measure(PlayedNotes played) {
        return Optional.ofNullable(played.replayId())
                .flatMap(replayStore::read)
                .flatMap(ReplayFormat::read)
                .map(motion -> NoteMotion.of(played.notes(), motion,
                        estimateRepository.findNoteSpeed(played.play().map().id()).orElse(null)));
    }

    private byte[] load(Optional<UUID> replayId, Instant endedAt) {
        return replayId.flatMap(replayStore::read)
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
