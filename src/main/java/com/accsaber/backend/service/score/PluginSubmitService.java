package com.accsaber.backend.service.score;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.TooManyRequestsException;
import com.accsaber.backend.model.dto.request.score.PluginSubmitRequest;
import com.accsaber.backend.model.dto.request.score.SubmitScoreRequest;
import com.accsaber.backend.model.dto.response.score.ScoreResponse;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.event.PlaySubmittedEvent;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.service.infra.ModifierCacheService;
import com.accsaber.backend.service.map.NoteLayoutService;
import com.accsaber.backend.util.ChartNote;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PluginSubmitService {

    private static final double SCORED_COMPLETION = 0.75;

    private final ScoreService scoreService;
    private final NoteLayoutService noteLayoutService;
    private final PlayRepository playRepository;
    private final ModifierCacheService modifierCacheService;
    private final SubmitNonceService nonceService;
    private final SubmitRateLimitService rateLimitService;
    private final ShortPlayRateLimitService shortPlayRateLimitService;
    private final ApplicationEventPublisher eventPublisher;

    public record Submission(Optional<ScoreResponse> score, Optional<Instant> replayFor) {
    }

    public Submission submit(PluginSubmitRequest body, PlayerUserDetails principal) {
        requireNewGameSubmission(body, principal);
        int played = PlayCuts.counted(body).size();
        List<ChartNote> layout = played == 0 ? List.of()
                : noteLayoutService.find(body.getMapDifficultyId()).orElse(List.of());
        boolean scored = isScored(played, layout.isEmpty() ? body.getTotalNotes() : layout.size());
        if (scored && !rateLimitService.tryAcquire(principal.getUserId())) {
            throw new TooManyRequestsException("Submitting too fast; wait 60s between scores");
        }
        if (!scored && !shortPlayRateLimitService.tryAcquire(principal.getUserId())) {
            throw new TooManyRequestsException("Too many short plays; try again in 10 minutes");
        }
        SubmitScoreRequest request = toSubmitRequest(body, principal.getUserId());
        Optional<Play> play = PlayCuts.pack(body, layout).map(packed -> toPlay(request, body, packed));
        boolean isNew = play.map(playRepository::record).orElse(0) == 1;
        Optional<ScoreResponse> score = scored ? scoreService.submitPlayer(request) : Optional.empty();
        if (isNew) {
            boolean pb = score.filter(ScoreResponse::isActive).isPresent();
            eventPublisher.publishEvent(new PlaySubmittedEvent(play.get(), pb));
        }
        return new Submission(score, play.map(Play::getEndedAt));
    }

    private void requireNewGameSubmission(PluginSubmitRequest body, PlayerUserDetails principal) {
        PlayerUserDetails.requireGameSession(principal);
        if (!nonceService.tryConsume(principal.getUserId(), body.getNonce())) {
            throw new ConflictException("Duplicate submission: nonce already used");
        }
    }

    private static boolean isScored(int played, int total) {
        return played == 0 || played >= SCORED_COMPLETION * total;
    }

    private static Play toPlay(SubmitScoreRequest request, PluginSubmitRequest body, PlayCuts.Packed packed) {
        return Play.builder()
                .userId(request.getUserId())
                .endedAt(request.getTimeSet())
                .mapDifficultyId(request.getMapDifficultyId())
                .endType(body.getEndType())
                .pauses(request.getPauses())
                .finishedTime(body.getFinishedTime())
                .modifierIds(request.getModifierIds().toArray(UUID[]::new))
                .cuts(packed.cuts())
                .swings(packed.swings())
                .bombHits(packed.bombHits())
                .wallHits(packed.wallHits())
                .pauseInfo(packed.pauseInfo())
                .build();
    }

    private SubmitScoreRequest toSubmitRequest(PluginSubmitRequest body, Long userId) {
        SubmitScoreRequest req = new SubmitScoreRequest();
        req.setUserId(userId);
        req.setMapDifficultyId(body.getMapDifficultyId());
        req.setScore(body.getScore());
        req.setScoreNoMods(body.getScoreNoMods());
        req.setRank(0);
        req.setRankWhenSet(0);
        req.setMaxCombo(body.getMaxCombo());
        req.setBadCuts(body.getBadCuts());
        req.setMisses(body.getMisses());
        req.setWallHits(body.getWallHits());
        req.setBombHits(body.getBombHits());
        req.setPauses(body.getPauses());
        req.setStreak115(body.getStreak115());
        req.setHmd(body.getHmd());
        Instant now = Instant.now();
        req.setTimeSet(body.getTimeSet() == null || body.getTimeSet().isAfter(now) ? now : body.getTimeSet());
        req.setModifierIds(resolveModifierCodes(body.getModifierCodes()));
        req.setPartial(body.isPartial());
        return req;
    }

    private List<UUID> resolveModifierCodes(List<String> codes) {
        if (codes == null) {
            return List.of();
        }
        Map<String, UUID> codeToId = modifierCacheService.getModifierCodeToId();
        return codes.stream()
                .filter(Objects::nonNull)
                .map(code -> codeToId.get(code.trim()))
                .filter(Objects::nonNull)
                .toList();
    }
}
