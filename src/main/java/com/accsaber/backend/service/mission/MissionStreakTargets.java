package com.accsaber.backend.service.mission;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.repository.score.ScoreRepository;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class MissionStreakTargets {

    private static final int MAP_RETRIES = 6;
    private static final int MIN_STREAK = 3;
    private static final double SCORES_PER_PB = 0.3;
    private static final double TOP_TIER_SKILL = 90.0;
    private static final double COMPLEXITY_BASE_FACTOR = 0.95;
    private static final double COMPLEXITY_FACTOR_STEP = 0.15;

    private final ScoreRepository scoreRepository;
    private final MissionTargetService targetService;
    private final MissionSkillService skillService;
    private final MissionPace pace;

    MissionTarget inCategory(MissionRequest request) {
        int usualCount = Math.clamp(Math.round(pace.usualPbs(request) * SCORES_PER_PB), request.minCount(),
                request.template().getTargetCountMax());
        List<Integer> weeks = scoreRepository.findWeeklyStreaks(request.userId(), request.category().getId(),
                Instant.now().minus(Duration.ofDays(7L * MissionPace.WEEKS_BACK)), usualCount);
        boolean knownWeeks = weeks.size() >= MissionPace.MIN_WEEKS_BACK;
        int streak = knownWeeks ? weeklyStreak(request.band(), weeks) : categoryStreak(request);
        if (streak < MIN_STREAK)
            return MissionBuilderService.failBuild("user-streak-too-low");
        int count = knownWeeks ? usualCount : request.minCount();
        return MissionTarget.of(request.band(), mission -> mission.targetStreak(streak).targetCount(count));
    }

    private static int weeklyStreak(MissionBand band, List<Integer> weeks) {
        return MissionPace.reachedIn(switch (band) {
            case easy -> 0.70;
            case medium -> 0.40;
            case hard -> 0.15;
            case extreme -> 0.05;
        }, weeks);
    }

    private int categoryStreak(MissionRequest request) {
        int usual = skillService.representativeUserStreak(request.userId(), request.category().getId(),
                request.band());
        return usual < MIN_STREAK ? 0 : Math.max(MIN_STREAK, (int) Math.round(usual * switch (request.band()) {
            case easy -> 0.7;
            case medium -> 1.0;
            case hard -> 1.3;
            case extreme -> 1.6;
        }));
    }

    MissionTarget onMap(MissionRequest request) {
        if (!request.canTargetAp())
            return MissionBuilderService.failBuild("no-skill-or-threshold-or-curve");
        Double threshold = skillService.liftedThreshold(request.draw().ctx(), request.category(),
                request.skill().getRawApForOneGain());
        Double pickAnchor = targetService.skillAnchor(threshold, request.band(), request.skill(),
                request.skillLevel());
        String lastReason = "no-eligible-map";
        for (int attempt = 0; attempt < MAP_RETRIES; attempt++) {
            MapPick pick = targetService.sampleEligibleMap(request.category(), pickAnchor,
                    request.category().getScoreCurve(), request.rng());
            if (pick == null) {
                lastReason = "no-eligible-map";
                continue;
            }
            int ability = abilityOn(request, pick);
            if (ability < MIN_STREAK) {
                lastReason = "user-streak-too-low-for-complexity";
                continue;
            }
            int reference = mapStreakReference(pick, ability);
            int streak = Math.max(MIN_STREAK, Math.min(streakTarget(request, reference), ability + 1));
            return MissionTarget.of(request.band(),
                    mission -> mission.targetMapDifficulty(pick.difficulty()).targetStreak(streak));
        }
        return MissionBuilderService.failBuild(lastReason);
    }

    private int abilityOn(MissionRequest request, MapPick pick) {
        ComplexityBand complexity = ComplexityBand.of(pick.complexity());
        MissionAssignmentContext.StreakBandKey key = new MissionAssignmentContext.StreakBandKey(
                request.category().getId(), complexity.index(), request.band());
        return request.draw().ctx().streakAbilityByComplexityBand().computeIfAbsent(key, k -> {
            MissionSkillService.RepresentativeStreak rep = skillService.representativeUserStreakForComplexityBand(
                    request.userId(), request.category().getId(), request.band(), complexity.from(),
                    complexity.to());
            return rep.fromComplexityBand() ? rep.value()
                    : (int) Math.round(rep.value()
                            * (COMPLEXITY_BASE_FACTOR - complexity.index() * COMPLEXITY_FACTOR_STEP));
        });
    }

    private int mapStreakReference(MapPick pick, int ability) {
        List<Integer> topStreaks = scoreRepository.findTopStreak115ValuesByMapDifficulty(
                pick.difficulty().getId(), PageRequest.of(0, 5));
        if (topStreaks.isEmpty())
            return ability;
        int max = topStreaks.get(0);
        double avg = topStreaks.stream().mapToInt(Integer::intValue).average().orElse(max);
        return Math.max(2, (int) Math.round(0.6 * avg + 0.4 * max));
    }

    private static int streakTarget(MissionRequest request, int reference) {
        boolean topTier = request.skillLevel() >= TOP_TIER_SKILL;
        MissionBand band = request.band();
        return switch (band) {
            case easy -> (int) Math.round(reference * 0.50);
            case medium -> (int) Math.round(reference * 0.70);
            case hard -> topTier ? reference : (int) Math.round(reference * 0.90);
            case extreme -> topTier ? reference + 1 : reference;
        };
    }
}
