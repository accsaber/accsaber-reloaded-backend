package com.accsaber.backend.service.mission;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.dto.response.score.ScoreResponse;
import com.accsaber.backend.model.entity.map.Batch;
import com.accsaber.backend.model.entity.map.BatchStatus;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.model.entity.user.UserRelationType;
import com.accsaber.backend.repository.map.BatchRepository;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.user.UserCategoryStatisticsRepository;
import com.accsaber.backend.repository.user.UserRelationRepository;
import com.accsaber.backend.service.clan.ClanRefCache;
import com.accsaber.backend.service.score.APCalculationService;
import com.accsaber.backend.util.Rounding;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class MissionScoreEvaluator {

    private static final String OVERALL_CODE = "overall";

    private final ScoreRepository scoreRepository;
    private final UserCategoryStatisticsRepository statisticsRepository;
    private final BatchRepository batchRepository;
    private final MapDifficultyRepository mapDifficultyRepository;
    private final UserRelationRepository userRelationRepository;

    double evaluate(UserMission mission, ScoreResponse score, Context ctx) {
        MissionType type = mission.getTemplate().getType();
        return switch (type) {
            case CAMPAIGN_COMPLETE_N, MISSIONS_COMPLETE_N, MEMBERS_PLAY_MAP_N, CUTS_115_N, NO_RESTART_STREAK_N,
                    PLAYTIME_IN_WINDOW, MIN_CUT_ON_MAP, ACC_FLOOR_ON_MAP, HALF_PB_ON_MAP, TRAILING_PB_ON_MAP, NOTE_GROUP_ACC_ON_MAP ->
                throw new IllegalStateException("Non-score-triggered mission type reached score evaluation: " + type);
            case SNIPE_RIVAL_ANY_MAP -> evalSnipeRivalAnyMap(mission, score, ctx);
            case AP_GAIN_OVERALL -> evalApGainOverall(score, ctx);
            case BATCH_PLAY_N -> evalBatchPlayN(mission, score, ctx);
            case PB_RANKED_BEFORE_N -> evalPbRankedBefore(mission, score);
            case PLAY_SPECIFIC_MAP -> isOnTarget(mission, score.getMapDifficultyId()) ? 1 : 0;
            case PLAY_N_MAPS -> evalPlayN(mission, score);
            case XP_IN_WINDOW -> evalXpWindow(mission, score);
            case ACC_ON_MAP -> evalAccOnMap(mission, score);
            case AP_ON_MAP -> evalApOnMap(mission, score);
            case PB_SPECIFIC_MAP -> evalPbSpecificMap(mission, score);
            case PB_ABOVE_THRESHOLD -> evalPbAboveThreshold(mission, score);
            case SNIPE_PLAYER_ON_MAP -> evalSnipe(mission, score);
            case STREAK_ON_MAP -> evalStreakOnMap(mission, score);
            case STREAK_N_IN_CATEGORY -> evalStreakNInCategory(mission, score);
            case STREAK_SUM_N -> evalStreakSum(mission, score);
            case COMEBACK_PB -> evalPbSpecificMap(mission, score);
            case SCORES_N -> evalScoresN(mission, score);
            case STALE_PB_N -> evalStalePb(mission, score);
            case NEAR_PB_ON_MAP -> evalNearPb(mission, score);
            case NO_PAUSE_N -> evalNoPause(mission, score);
            case SNIPE_PLAYER_N_MAPS -> evalPassPlayer(mission, score);
            case SNIPE_CLANMATE_ANY_MAP -> evalPass(mission, score, ClanRefCache.clanmateIds(ctx.userId));
            case DISTINCT_MAPS_N -> evalDistinctMap(mission, score);
            case NEW_TOP_PLAY_N -> evalNewTopPlay(mission, score);
            case PB_ACC_GAIN -> evalPbAccGain(mission, score);
        };
    }

    private double evalScoresN(UserMission mission, ScoreResponse score) {
        if (!score.isActive())
            return 0;
        if (!isInScope(mission, score.getCategoryId()))
            return 0;
        return 1;
    }

    private double evalStreakNInCategory(UserMission mission, ScoreResponse score) {
        if (!isInScope(mission, score.getCategoryId()))
            return 0;
        if (mission.getTargetStreak() == null)
            return 0;
        Integer streak = score.getStreak115();
        if (streak == null || streak < mission.getTargetStreak())
            return 0;
        return 1;
    }

    private double evalStreakSum(UserMission mission, ScoreResponse score) {
        if (!isInScope(mission, score.getCategoryId()))
            return 0;
        Integer streak = score.getStreak115();
        if (streak == null || streak <= 0)
            return 0;
        return streak;
    }

    private double evalStreakOnMap(UserMission mission, ScoreResponse score) {
        if (!isOnTarget(mission, score.getMapDifficultyId()))
            return 0;
        if (mission.getTargetStreak() == null)
            return 0;
        Integer streak = score.getStreak115();
        return streak != null && streak >= mission.getTargetStreak() ? 1 : 0;
    }

    static boolean isInScope(UserMission mission, UUID categoryId) {
        return mission.getCategory() == null || OVERALL_CODE.equals(mission.getCategory().getCode())
                || mission.getCategory().getId().equals(categoryId);
    }

    private double evalPlayN(UserMission mission, ScoreResponse score) {
        return isInScope(mission, score.getCategoryId()) ? 1 : 0;
    }

    private double evalXpWindow(UserMission mission, ScoreResponse score) {
        if (!isInScope(mission, score.getCategoryId()))
            return 0;
        if (score.getXpGained() == null)
            return 0;
        return Rounding.round(score.getXpGained(), 0);
    }

    private double evalAccOnMap(UserMission mission, ScoreResponse score) {
        if (!isOnTarget(mission, score.getMapDifficultyId()))
            return 0;
        return score.isActive() && reachesTargetAcc(mission, score.getAccuracy()) ? 1 : 0;
    }

    static boolean reachesTargetAcc(UserMission mission, Double acc) {
        return acc != null && mission.getTargetAcc() != null
                && displayedAcc(acc).compareTo(displayedAcc(mission.getTargetAcc())) >= 0;
    }

    private static Double displayedAcc(Double acc) {
        return Rounding.round(acc, 4);
    }

    private double evalApOnMap(UserMission mission, ScoreResponse score) {
        if (!isOnTarget(mission, score.getMapDifficultyId()))
            return 0;
        if (!score.isActive())
            return 0;
        boolean met = score.getAp() != null && mission.getTargetAp() != null
                && score.getAp().compareTo(mission.getTargetAp()) >= 0;
        return met ? 1 : 0;
    }

    private double evalPbSpecificMap(UserMission mission, ScoreResponse score) {
        if (!isOnTarget(mission, score.getMapDifficultyId()))
            return 0;
        return score.isActive() ? 1 : 0;
    }

    private double evalPbAboveThreshold(UserMission mission, ScoreResponse score) {
        if (!isInScope(mission, score.getCategoryId()))
            return 0;
        if (!score.isActive() || score.getAp() == null || mission.getTargetThresholdAp() == null)
            return 0;
        Score previousPb = previousPb(score);
        if (previousPb == null)
            return 0;
        Double priorAp = previousPb.getAp();
        if (priorAp == null || priorAp.compareTo(mission.getTargetThresholdAp()) < 0)
            return 0;
        if (score.getAp().compareTo(priorAp) <= 0)
            return 0;
        return 1;
    }

    private Score previousPb(ScoreResponse score) {
        return scoreRepository.findById(score.getId()).map(Score::getSupersedes).orElse(null);
    }

    private double evalStalePb(UserMission mission, ScoreResponse score) {
        if (!isInScope(mission, score.getCategoryId()))
            return 0;
        double minAp = mission.getTargetThresholdAp() != null ? mission.getTargetThresholdAp() : 0;
        if (score.getAp() < minAp)
            return 0;
        EventMissionTargets targets = mission.getTemplate().getEventTargets();
        Instant playedAt = playedAt(score);
        boolean requirePb = Boolean.TRUE.equals(targets.requirePb());
        Instant oldBefore = lookbackStart(mission, playedAt);
        Long userId = Long.valueOf(score.getUserId());
        if (!requirePb && !scoreRepository.hasPbBefore(userId, score.getMapDifficultyId(), oldBefore))
            return 0;
        return scoreRepository.hasPbOrQualifyingPlaySince(userId, score.getMapDifficultyId(), score.getId(), playedAt,
                oldBefore, requirePb ? playedAt : mission.getAssignedAt(), minAp) ? 0 : 1;
    }

    private double evalDistinctMap(UserMission mission, ScoreResponse score) {
        if (!isInScope(mission, score.getCategoryId()) || score.isPartial())
            return 0;
        return scoreRepository.hasEarlierClanScoreOnMap(score.getId(), mission.getClan().getId(),
                lookbackStart(mission, playedAt(score))) ? 0 : 1;
    }

    private static Instant lookbackStart(UserMission mission, Instant playedAt) {
        return playedAt.minus(Duration.ofDays(mission.getDays()));
    }

    private static Instant playedAt(ScoreResponse score) {
        return score.getTimeSet() != null ? score.getTimeSet() : Instant.now();
    }

    private double evalNearPb(UserMission mission, ScoreResponse score) {
        return isOnTarget(mission, score.getMapDifficultyId()) && reachesTargetAcc(mission, score.getAccuracy()) ? 1 : 0;
    }

    private double evalNoPause(UserMission mission, ScoreResponse score) {
        return isInScope(mission, score.getCategoryId()) && Integer.valueOf(0).equals(score.getPauses()) ? 1 : 0;
    }

    private double evalPassPlayer(UserMission mission, ScoreResponse score) {
        return mission.getTargetPlayer() == null ? 0
                : evalPass(mission, score, List.of(mission.getTargetPlayer().getId()));
    }

    private double evalPass(UserMission mission, ScoreResponse score, List<Long> playerIds) {
        if (!isInScope(mission, score.getCategoryId()) || !score.isActive())
            return 0;
        return scoreRepository.passesAnyPlayer(score.getId(), playerIds) ? 1 : 0;
    }

    private double evalNewTopPlay(UserMission mission, ScoreResponse score) {
        if (!isInScope(mission, score.getCategoryId()) || !score.isActive())
            return 0;
        if (score.getRankWhenSet() > mission.getTargetRank())
            return 0;
        Score previousPb = previousPb(score);
        return previousPb == null || previousPb.getRank() > mission.getTargetRank() ? 1 : 0;
    }

    private double evalPbAccGain(UserMission mission, ScoreResponse score) {
        if (!isInScope(mission, score.getCategoryId()) || !score.isActive())
            return 0;
        Score previousPb = previousPb(score);
        if (previousPb == null)
            return 0;
        double previousAcc = APCalculationService.computeAccuracy(previousPb.getScore(),
                previousPb.getMapDifficulty().getMaxScore());
        return reachesTargetAcc(mission, score.getAccuracy() - previousAcc) ? 1 : 0;
    }

    private double evalSnipe(UserMission mission, ScoreResponse score) {
        if (!isOnTarget(mission, score.getMapDifficultyId()))
            return 0;
        if (!score.isActive())
            return 0;
        boolean met = score.getScore() != null && mission.getTargetScore() != null
                && score.getScore() > mission.getTargetScore();
        return met ? 1 : 0;
    }

    static boolean isOnTarget(UserMission mission, UUID mapDifficultyId) {
        return mission.getTargetMapDifficulty() != null
                && mission.getTargetMapDifficulty().getId().equals(mapDifficultyId);
    }

    private double evalSnipeRivalAnyMap(UserMission mission, ScoreResponse score, Context ctx) {
        if (!isInScope(mission, score.getCategoryId()))
            return 0;
        if (!score.isActive() || score.getScore() == null)
            return 0;
        List<Long> rivalIds = rivals(ctx);
        if (rivalIds.isEmpty())
            return 0;
        if (!scoreRepository.existsRivalScoreBelow(score.getMapDifficultyId(), rivalIds, score.getScore()))
            return 0;
        return 1;
    }

    private double evalApGainOverall(ScoreResponse score, Context ctx) {
        if (!score.isActive())
            return 0;
        Double gained = statisticsRepository
                .findActiveApGainOverPrevious(ctx.userId, OVERALL_CODE)
                .orElse(0.0);
        return Math.signum(gained) > 0 ? gained : 0;
    }

    private double evalBatchPlayN(UserMission mission, ScoreResponse score, Context ctx) {
        if (!isInScope(mission, score.getCategoryId()))
            return 0;
        UUID latestBatchId = latestReleasedBatchId(ctx);
        if (latestBatchId == null)
            return 0;
        if (!mapDifficultyRepository.existsByIdAndBatch_Id(score.getMapDifficultyId(), latestBatchId))
            return 0;
        return 1;
    }

    private double evalPbRankedBefore(UserMission mission, ScoreResponse score) {
        if (!isInScope(mission, score.getCategoryId()))
            return 0;
        if (!score.isActive() || mission.getTargetRankedBefore() == null)
            return 0;
        EventMissionTargets targets = mission.getTemplate().getEventTargets();
        Instant rankedAfter = targets != null && targets.rankedAfter() != null ? targets.rankedAfter() : Instant.EPOCH;
        return mapDifficultyRepository.existsByIdAndRankedAtGreaterThanEqualAndRankedAtBefore(
                score.getMapDifficultyId(), rankedAfter, mission.getTargetRankedBefore()) ? 1 : 0;
    }

    static final class Context {
        private final Long userId;
        private List<Long> rivals;
        private UUID latestReleasedBatchId;
        private boolean latestReleasedBatchResolved;

        Context(Long userId) {
            this.userId = userId;
        }
    }

    private List<Long> rivals(Context ctx) {
        if (ctx.rivals == null) {
            ctx.rivals = userRelationRepository.findActiveTargetUserIdsByTypes(ctx.userId,
                    List.of(UserRelationType.rival));
        }
        return ctx.rivals;
    }

    private UUID latestReleasedBatchId(Context ctx) {
        if (!ctx.latestReleasedBatchResolved) {
            ctx.latestReleasedBatchId = batchRepository
                    .findFirstByStatusOrderByReleasedAtDesc(BatchStatus.RELEASED)
                    .map(Batch::getId).orElse(null);
            ctx.latestReleasedBatchResolved = true;
        }
        return ctx.latestReleasedBatchId;
    }
}
