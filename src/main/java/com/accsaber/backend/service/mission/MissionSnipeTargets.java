package com.accsaber.backend.service.mission;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.repository.score.ScoreRepository;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class MissionSnipeTargets {

    private static final PageRequest CANDIDATES = PageRequest.of(0, 100);
    private static final int MAP_RETRIES = 8;

    private final ScoreRepository scoreRepository;
    private final MissionCalibrationService calibrationService;
    private final MissionTargetService targetService;
    private final MissionSkillService skillService;

    private record Setup(MissionRequest request, Double anchor, double playerSkill) {
    }

    private record Window(Double targetAp, Double maxAp, Double minAp) {
    }

    MissionTarget onMap(MissionRequest request) {
        if (!request.canTargetAp())
            return MissionBuilderService.failBuild("no-skill-or-threshold-or-curve");
        MissionAssignmentContext ctx = request.draw().ctx();
        Double threshold = skillService.liftedThreshold(ctx, request.category(),
                request.skill().getRawApForOneGain());
        Setup setup = new Setup(request, threshold * targetService.snipeBandFraction(request.band()),
                skillService.liftedSkillLevel(ctx, request.category(), request.skillLevel()));
        for (int attempt = 0; attempt < MAP_RETRIES; attempt++) {
            MapPick pick = targetService.sampleEligibleMap(request.category(), setup.anchor(),
                    request.category().getScoreCurve(), request.rng());
            if (pick == null)
                break;
            if (targetService.isWrBelowFloor(pick, request))
                continue;
            Optional<Score> mine = scoreRepository.findByUser_IdAndMapDifficulty_IdAndActiveTrue(request.userId(),
                    pick.difficulty().getId());
            Score target = findTarget(setup, pick, mine);
            if (target != null)
                return aimedAt(request, pick, target, mine);
        }
        return MissionBuilderService.failBuild("no-snipe-candidate-within-band");
    }

    private MissionTarget aimedAt(MissionRequest request, MapPick pick, Score target, Optional<Score> mine) {
        double distance = mine
                .map(score -> Math.max(
                        target.getAp() - skillService.ageAdjustedUserAp(score, request.skill().getTopAp()), 0.0))
                .orElseGet(() -> equivalentClimb(request, pick, target.getAp()));
        return new MissionTarget(request.band(), distance, 1.0,
                mission -> MissionScoreTargets.aimAt(mission, pick.difficulty(), target, distance));
    }

    private double equivalentClimb(MissionRequest request, MapPick pick, Double targetAp) {
        Double lifted = calibrationService.bandLiftedFloorAp(targetAp, pick.complexity(),
                request.category().getScoreCurve(), request.band());
        return lifted == null ? 0.0 : Math.max(lifted - targetAp, 0.0);
    }

    private Score findTarget(Setup setup, MapPick pick, Optional<Score> mine) {
        Double pbAp = mine.map(Score::getAp).orElse(null);
        Window window = pbAp != null && pbAp > 0 ? windowAbovePb(setup, pick, pbAp) : windowWithoutPb(setup, pick);
        return window == null ? null : pickCandidate(setup, pick, mine.map(Score::getScore).orElse(0), window);
    }

    private Window windowAbovePb(Setup setup, MapPick pick, Double pbAp) {
        MissionRequest request = setup.request();
        Double lifted = calibrationService.bandLiftedFloorAp(pbAp, pick.complexity(),
                request.category().getScoreCurve(), request.band());
        Double capped = capAtTopAp(setup, Math.max(lifted, skillFloor(setup)));
        capped = targetService.applyLeaderboardDensityDampener(capped, request.band(), pick, request.draw().cache(),
                pbAp);
        return capped <= pbAp ? null : new Window(capped, capped, pbAp);
    }

    private Window windowWithoutPb(Setup setup, MapPick pick) {
        MissionRequest request = setup.request();
        MissionBand band = request.band();
        Double mapTarget = targetService.mapAwareTarget(pick.difficulty().getId(), request.category().getId(),
                setup.playerSkill(), null, band);
        Double target = Math.max(targetService.blendSkillAndMapTarget(setup.anchor(), mapTarget), skillFloor(setup));
        target = targetService.applyLeaderboardDensityDampener(capAtTopAp(setup, target), band, pick,
                request.draw().cache(), null);
        if (target == null)
            return null;
        return new Window(target, capAtTopAp(setup, target * slack(band)), target * floorFraction(band));
    }

    private Double skillFloor(Setup setup) {
        return setup.anchor() * targetService.skillFloorFraction(setup.request().band());
    }

    private Double capAtTopAp(Setup setup, Double ap) {
        return targetService.capExtremeAtTopAp(ap, setup.request().band(), setup.request().skill(),
                setup.playerSkill());
    }

    private Score pickCandidate(Setup setup, MapPick pick, int baseline, Window window) {
        MissionRequest request = setup.request();
        double maxSkillDistance = MissionScoreTargets.snipeMaxSkillDistance(request.band());
        List<Score> viable = scoreRepository.findSnipeCandidatesAboveBaselineWithSkill(pick.difficulty().getId(),
                request.userId(), baseline, request.category().getId(), window.targetAp(), CANDIDATES).stream()
                .filter(row -> Math.abs((Double) row[1] - setup.playerSkill()) <= maxSkillDistance)
                .map(row -> (Score) row[0])
                .filter(score -> window.maxAp() == null || score.getAp() <= window.maxAp())
                .filter(score -> score.getAp() >= window.minAp())
                .sorted(Comparator.comparingDouble(score -> Math.abs(score.getAp() - window.targetAp())))
                .toList();
        return viable.isEmpty() ? null : viable.get(request.rng().nextInt(Math.min(3, viable.size())));
    }

    private static double slack(MissionBand band) {
        return switch (band) {
            case easy -> 1.00;
            case medium -> 1.01;
            case hard -> 1.03;
            case extreme -> 1.04;
        };
    }

    private static double floorFraction(MissionBand band) {
        return switch (band) {
            case easy -> 0.95;
            case medium -> 0.97;
            case hard -> 0.99;
            case extreme -> 1.01;
        };
    }
}
