package com.accsaber.backend.service.mission;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.stereotype.Component;

import com.accsaber.backend.model.entity.Curve;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.mission.MapOfTheDayRepository;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.util.Rounding;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class MissionMapTargets {

    private static final int MAP_RETRIES = 6;
    private static final int MOST_PLAYED_DAYS = 7;
    private static final int LEAST_PLAYED_DAYS = 90;
    private static final int TOP_PLAYERS = 400;

    private final ScoreRepository scoreRepository;
    private final MapDifficultyRepository mapDifficultyRepository;
    private final MissionCalibrationService calibrationService;
    private final MissionTargetService targetService;
    private final MissionSkillService skillService;
    private final MapOfTheDayRepository mapOfTheDayRepository;
    private final MissionRolloverService rolloverService;

    private record Setup(MissionRequest request, Double threshold, Double pickAnchor) {
    }

    private record Capped(Double ap, String rejectReason) {
    }

    private record Picked(MapPick map, Optional<Score> pb, double ap, MissionBand band) {
    }

    MissionTarget accOrAp(MissionRequest request) {
        Picked picked = pickMap(request, pb -> bandAgainstPb(request, pb));
        if (picked == null)
            return null;
        MapPick map = picked.map();
        Double acc = calibrationService.targetAccuracy(picked.ap(), map.complexity(),
                request.category().getScoreCurve(), request.skill().getTopAp());
        boolean byAcc = request.template().getType() == MissionType.ACC_ON_MAP;
        return MissionTarget.of(picked.band(), mission -> mission
                .targetMapDifficulty(map.difficulty())
                .targetScore(map.maxScore() == null ? null : (int) Rounding.round(map.maxScore() * acc, 0))
                .targetAcc(byAcc ? acc : null)
                .targetAp(byAcc ? null : picked.ap()));
    }

    MissionTarget newPb(MissionRequest request) {
        if (request.settings() != null && request.settings().popular() != null)
            return newPbOn(request, request.settings().popular() ? mostPlayedMapId(request) : leastPlayedMapId(request));
        Picked picked = pickMap(request, pb -> pbBand(request, pb));
        return picked == null ? null
                : new MissionTarget(picked.band(), null, skillService.pbFreshnessBoost(picked.pb().orElse(null)),
                        mission -> mission.targetMapDifficulty(picked.map().difficulty()).targetAp(picked.ap()));
    }

    MissionTarget mapOfTheDay(MissionRequest request) {
        return mapOfTheDayRepository.findById(rolloverService.dayOf(Instant.now()))
                .map(today -> MissionTarget.of(request.band(),
                        mission -> mission.targetMapDifficulty(today.getMapDifficulty())))
                .orElseGet(() -> MissionBuilderService.failBuild("no-map-of-the-day"));
    }

    private UUID mostPlayedMapId(MissionRequest request) {
        return request.draw().cache().mostPlayedMapByCategory().computeIfAbsent(request.category().getId(),
                categoryId -> scoreRepository.findMostPlayedMapId(categoryId, TOP_PLAYERS,
                        Instant.now().minus(Duration.ofDays(MOST_PLAYED_DAYS))));
    }

    private UUID leastPlayedMapId(MissionRequest request) {
        return request.draw().cache().leastPlayedMapByCategory().computeIfAbsent(request.category().getId(),
                categoryId -> scoreRepository.findLeastPlayedMapId(categoryId, TOP_PLAYERS,
                        Instant.now().minus(Duration.ofDays(LEAST_PLAYED_DAYS))));
    }

    private MissionTarget newPbOn(MissionRequest request, UUID mapDifficultyId) {
        if (mapDifficultyId == null)
            return MissionBuilderService.failBuild("no-map-of-the-week");
        MapDifficulty difficulty = mapDifficultyRepository.findById(mapDifficultyId).orElseThrow();
        Optional<Score> pb = scoreRepository.findByUser_IdAndMapDifficulty_IdAndActiveTrue(request.userId(),
                mapDifficultyId);
        return new MissionTarget(pbBand(request, pb), null, skillService.pbFreshnessBoost(pb.orElse(null)),
                mission -> mission.targetMapDifficulty(difficulty));
    }

    private MissionBand pbBand(MissionRequest request, Optional<Score> pb) {
        double beaten = pb.map(score -> scoreRepository.findShareOfScoresBelowAp(request.userId(),
                request.category().getId(), score.getAp())).orElse(0.0);
        if (beaten >= 0.9)
            return MissionBand.extreme;
        if (beaten >= 0.8)
            return MissionBand.hard;
        return beaten >= 0.4 ? MissionBand.medium : MissionBand.easy;
    }

    private MissionBand bandAgainstPb(MissionRequest request, Optional<Score> pb) {
        if (request.draw().forcedBand() != null || pb.isEmpty())
            return request.band();
        Double maxWeightedAp = scoreRepository.findMaxWeightedApByUserAndCategory(request.userId(),
                request.category().getId());
        return targetService.blendBands(request.band(),
                targetService.bandFromWeightedRatio(pb.get().getWeightedAp(), maxWeightedAp));
    }

    private Picked pickMap(MissionRequest request, Function<Optional<Score>, MissionBand> bandFor) {
        if (!request.canTargetAp())
            return MissionBuilderService.failBuild("no-skill-or-threshold-or-curve");
        Double threshold = skillService.liftedThreshold(request.draw().ctx(), request.category(),
                request.skill().getRawApForOneGain());
        Setup setup = new Setup(request, threshold,
                targetService.skillAnchor(threshold, request.band(), request.skill(), request.skillLevel()));
        String lastReason = "no-eligible-map";
        for (int attempt = 0; attempt < MAP_RETRIES; attempt++) {
            MapPick map = targetService.sampleEligibleMap(request.category(), setup.pickAnchor(),
                    request.category().getScoreCurve(), request.rng());
            if (map == null)
                return MissionBuilderService.failBuild("no-eligible-map");
            if (targetService.isWrBelowFloor(map, request)) {
                lastReason = "map-wr-below-user-tier";
                continue;
            }
            Optional<Score> pb = scoreRepository.findByUser_IdAndMapDifficulty_IdAndActiveTrue(request.userId(),
                    map.difficulty().getId());
            MissionBand band = bandFor.apply(pb);
            Capped target = cappedTarget(setup, map, band, pb.map(Score::getAp).orElse(null));
            if (target.rejectReason() == null)
                return new Picked(map, pb, target.ap(), band);
            lastReason = target.rejectReason();
        }
        return MissionBuilderService.failBuild(lastReason);
    }

    private Capped cappedTarget(Setup setup, MapPick map, MissionBand band, Double pbAp) {
        MissionRequest request = setup.request();
        Double skillAnchored = band == request.band() ? setup.pickAnchor()
                : targetService.skillAnchor(setup.threshold(), band, request.skill(), request.skillLevel());
        Double target = capped(request.on(band), map, uncapped(request.on(band), map, skillAnchored, pbAp), pbAp);
        if (pbAp != null && target <= pbAp)
            return new Capped(null, "target-below-existing-after-caps");
        if (target < minMeaningfulTarget(request.on(band), skillAnchored))
            return new Capped(null, "target-below-min-meaningful");
        return new Capped(target, null);
    }

    private Double uncapped(MissionRequest request, MapPick map, Double skillAnchored, Double pbAp) {
        MissionBand band = request.band();
        Double mapTarget = targetService.mapAwareTarget(map.difficulty().getId(), request.category().getId(),
                request.skillLevel(), pbAp, band);
        Double target = Math.max(targetService.blendSkillAndMapTarget(skillAnchored, mapTarget),
                skillAnchored * targetService.skillFloorFraction(band));
        Double liftedFloor = calibrationService.bandLiftedFloorAp(pbAp, map.complexity(),
                request.category().getScoreCurve(), band);
        return liftedFloor == null ? target : Math.max(target, liftedFloor);
    }

    private Double capped(MissionRequest request, MapPick map, Double uncapped, Double pbAp) {
        MissionBand band = request.band();
        MissionPoolCache cache = request.draw().cache();
        Double target = targetService.capExtremeAtTopAp(uncapped, band, request.skill(), request.skillLevel());
        target = targetService.capAtMapRealisticCeiling(target, map, request.category().getScoreCurve(), band, cache,
                request.skillLevel());
        target = targetService.applyLeaderboardDensityDampener(target, band, map, cache, pbAp);
        return capAtComplexity(request, map, target);
    }

    private static double minMeaningfulTarget(MissionRequest request, Double skillAnchored) {
        return switch (request.band()) {
            case easy, medium -> skillAnchored * 0.80;
            case hard, extreme -> request.skill().getTopAp() * 0.70;
        };
    }

    Double capAtComplexity(MissionRequest request, MapPick map, Double targetAp) {
        Curve scoreCurve = request.category().getScoreCurve();
        double shift = scoreCurve.getShift() != null ? scoreCurve.getShift() : 0.0;
        double headroom = map.complexity() - shift;
        if (headroom <= 0)
            return targetAp;
        Double representative = representativeNormalizedAp(request, shift, ComplexityBand.of(map.complexity()));
        if (representative == null || representative <= 0)
            return targetAp;
        return Math.min(targetAp, representative * headroom * complexityCapMultiplier(request.band()));
    }

    private Double representativeNormalizedAp(MissionRequest request, double shift, ComplexityBand complexity) {
        UUID categoryId = request.category().getId();
        MissionAssignmentContext.ComplexityBandKey key = new MissionAssignmentContext.ComplexityBandKey(categoryId,
                complexity.index());
        return request.draw().ctx().normalizedApByComplexityBand()
                .computeIfAbsent(key, k -> Optional.ofNullable(skillService
                        .representativeNormalizedApForComplexityBand(request.userId(), categoryId, shift,
                                complexity.from(), complexity.to())))
                .orElse(null);
    }

    private static double complexityCapMultiplier(MissionBand band) {
        return switch (band) {
            case easy -> 1.03;
            case medium -> 1.06;
            case hard -> 1.10;
            case extreme -> 1.15;
        };
    }
}
