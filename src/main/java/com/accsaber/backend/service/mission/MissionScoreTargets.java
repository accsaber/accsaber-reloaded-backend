package com.accsaber.backend.service.mission;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.UserMission.UserMissionBuilder;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.entity.user.UserCategorySkill;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.user.UserCategorySkillRepository;
import com.accsaber.backend.service.clan.ClanRefCache;
import com.accsaber.backend.service.score.APCalculationService;
import com.accsaber.backend.util.Rounding;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class MissionScoreTargets {

    private static final int TOP_SCORES = 100;
    private static final int MIN_SCORES = 5;
    private static final int MIN_MAPS_AHEAD = 6;
    private static final int COMEBACK_DAYS = 365;
    private static final double MIN_ACC_STEP = 0.0005;
    private static final Pageable CANDIDATES = PageRequest.of(0, 25);
    private static final Pageable RECENT_PBS = PageRequest.of(0, 50);

    private final ScoreRepository scoreRepository;
    private final UserCategorySkillRepository skillRepository;
    private final MissionPace pace;

    MissionTarget stalePb(MissionRequest request) {
        List<Score> stale = bestOlderThan(request);
        if (stale.size() < MIN_SCORES)
            return MissionBuilderService.failBuild("too-few-stale-scores");
        double percentile = switch (request.band()) {
            case easy -> 0.80;
            case medium -> 0.60;
            case hard -> 0.40;
            case extreme -> 0.20;
        };
        int anchor = Math.min(stale.size() - 1, (int) Math.round(stale.size() * percentile));
        int count = pace.pbs(request);
        return MissionTarget.of(request.band(), mission -> mission
                .targetThresholdAp(Math.floor(stale.get(anchor).getAp()))
                .targetCount(Math.min(count, anchor + 1)));
    }

    MissionTarget nearPb(MissionRequest request) {
        List<Score> best = bestOlderThan(request);
        if (best.isEmpty())
            return MissionBuilderService.failBuild("no-older-scores");
        Score pb = best.get(request.rng().nextInt(best.size()));
        double share = switch (request.band()) {
            case easy -> 0.25;
            case medium -> 0.15;
            case hard -> 0.10;
            case extreme -> 0.07;
        };
        double acc = accuracy(pb);
        return MissionTarget.of(request.band(), mission -> mission
                .targetMapDifficulty(pb.getMapDifficulty())
                .targetAcc(Rounding.round(acc - Math.max(MIN_ACC_STEP, share * (1 - acc)), 4)));
    }

    MissionTarget newTopPlay(MissionRequest request) {
        List<Double> aps = scoreRepository.findActiveApsByUserAndCategoryOrderByApDesc(request.userId(),
                request.category().getId());
        if (aps.size() < MIN_SCORES * 2)
            return MissionBuilderService.failBuild("too-few-scores-in-category");
        int depth = Math.min(aps.size() / 2, switch (request.band()) {
            case easy -> 30;
            case medium -> 20;
            case hard -> 10;
            case extreme -> 5;
        });
        return MissionTarget.of(request.band(),
                mission -> mission.targetCount(depth).targetThresholdAp(Math.ceil(aps.get(depth - 1))));
    }

    MissionTarget pbAccGain(MissionRequest request) {
        List<Double> gains = scoreRepository
                .findRecentPbAccGains(request.userId(), request.category().getId(), RECENT_PBS).stream()
                .sorted()
                .toList();
        if (gains.size() < MIN_SCORES)
            return MissionBuilderService.failBuild("too-few-improved-pbs");
        double percentile = switch (request.band()) {
            case easy -> 0.25;
            case medium -> 0.50;
            case hard -> 0.75;
            case extreme -> 0.90;
        };
        double gain = Math.max(MIN_ACC_STEP, gains.get((int) (gains.size() * percentile)));
        return MissionTarget.of(request.band(), mission -> mission.targetAcc(Rounding.round(gain, 4)));
    }

    MissionTarget passPlayer(MissionRequest request) {
        boolean clanmate = request.settings() != null && Boolean.TRUE.equals(request.settings().clanmate());
        int count = switch (request.band()) {
            case easy, medium -> 1;
            case hard -> 2;
            case extreme -> 3;
        };
        List<Long> candidates = skillRepository.findNearestUserIds(request.category().getId(), request.userId(),
                request.skillLevel(), snipeMaxSkillDistance(request.band()), clanmate,
                ClanRefCache.clanmateIds(request.userId()), CANDIDATES);
        List<User> ahead = candidates.isEmpty() ? List.of()
                : scoreRepository.findPlayersAheadOnMaps(request.userId(), request.category().getId(), candidates,
                        MIN_MAPS_AHEAD);
        if (ahead.isEmpty())
            return MissionBuilderService.failBuild("no-similar-player-ahead");
        User target = ahead.get(request.rng().nextInt(ahead.size()));
        return MissionTarget.of(request.band(), mission -> mission.targetPlayer(target).targetCount(count));
    }

    MissionTarget takeBack(MissionRequest request) {
        List<Object[]> passes = scoreRepository.findRecentPassesOnUser(request.userId(),
                request.category().getId(), daysAgo(request.settings().days()), request.skillLevel(),
                snipeMaxSkillDistance(request.band()), CANDIDATES);
        if (passes.isEmpty())
            return MissionBuilderService.failBuild("nobody-similar-passed-recently");
        Object[] pass = passes.get(request.rng().nextInt(passes.size()));
        Score theirs = (Score) pass[0];
        double distance = Math.max(theirs.getAp() - (Double) pass[1], 0.0);
        return MissionTarget.of(request.band(),
                mission -> aimAt(mission, theirs.getMapDifficulty(), theirs, distance));
    }

    MissionTarget comeback(MissionRequest request) {
        List<Score> old = scoreRepository.findActiveByUserAndCategoryOlderThan(request.userId(),
                request.category().getId(), daysAgo(COMEBACK_DAYS));
        if (old.isEmpty())
            return MissionBuilderService.failBuild("no-old-scores-for-comeback");
        Score chosen = old.get(request.rng().nextInt(old.size()));
        return MissionTarget.of(comebackBand(request.skill()),
                mission -> mission.targetMapDifficulty(chosen.getMapDifficulty()));
    }

    private static MissionBand comebackBand(UserCategorySkill skill) {
        Double threshold = skill != null ? skill.getRawApForOneGain() : null;
        if (threshold == null || threshold < 600)
            return MissionBand.easy;
        return threshold < 950 ? MissionBand.medium : MissionBand.hard;
    }

    static UserMissionBuilder aimAt(UserMissionBuilder mission, MapDifficulty difficulty, Score target,
            double distance) {
        return mission
                .targetMapDifficulty(difficulty)
                .targetPlayer(target.getUser())
                .targetScore(target.getScore())
                .targetAp(target.getAp())
                .targetAcc(APCalculationService.computeAccuracy(target.getScoreNoMods(), difficulty.getMaxScore()))
                .snipeDistance(distance);
    }

    static double snipeMaxSkillDistance(MissionBand band) {
        return switch (band) {
            case easy -> 5.0;
            case medium -> 8.0;
            case hard -> 12.0;
            case extreme -> 18.0;
        };
    }

    private List<Score> bestOlderThan(MissionRequest request) {
        return scoreRepository
                .findActiveByUserAndCategoryOlderThan(request.userId(), request.category().getId(),
                        daysAgo(request.settings().days()))
                .stream()
                .sorted(Comparator.comparingDouble(Score::getAp).reversed())
                .limit(TOP_SCORES)
                .toList();
    }

    private static Instant daysAgo(int days) {
        return Instant.now().minus(Duration.ofDays(days));
    }

    private static double accuracy(Score score) {
        return APCalculationService.computeAccuracy(score.getScore(), score.getMapDifficulty().getMaxScore());
    }
}
