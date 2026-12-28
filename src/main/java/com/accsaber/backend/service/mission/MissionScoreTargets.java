package com.accsaber.backend.service.mission;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.UserMission.UserMissionBuilder;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.entity.user.UserCategorySkill;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.score.ScoreRepository.PassCount;
import com.accsaber.backend.repository.score.ScoreRepository.PlayedRank;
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
    private static final int OLD_SCORES = 30;
    private static final int MIN_MAPS_AHEAD = 6;
    private static final int PASS_DAYS = 30;
    private static final double PASS_REACH = 12.0;
    private static final double CLANMATE_REACH = 18.0;
    private static final int MAX_RANK = 500;
    private static final int COMEBACK_DAYS = 365;
    private static final double MIN_ACC_STEP = 0.0005;
    private static final Pageable CANDIDATES = PageRequest.of(0, 25);
    private static final Pageable RECENT_PBS = PageRequest.of(0, 50);

    private final ScoreRepository scoreRepository;
    private final UserCategorySkillRepository skillRepository;
    private final MissionPace pace;

    MissionTarget stalePb(MissionRequest request) {
        List<Score> best = bestOlderThan(request, 0);
        int days = Math.max(request.settings().days(), daysToOldest(best));
        List<Score> stale = best.stream().filter(score -> !score.getTimeSet().isAfter(daysAgo(days))).toList();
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
                .targetDays(days)
                .targetThresholdAp(Math.floor(stale.get(anchor).getAp()))
                .targetCount(Math.min(count, anchor + 1)));
    }

    private static int daysToOldest(List<Score> scores) {
        return scores.stream()
                .map(Score::getTimeSet)
                .sorted()
                .limit(OLD_SCORES)
                .reduce((older, newer) -> newer)
                .map(timeSet -> (int) Duration.between(timeSet, Instant.now()).toDays())
                .orElse(0);
    }

    MissionTarget nearPb(MissionRequest request) {
        List<Score> best = bestOlderThan(request, request.settings().days());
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
        Collection<List<PlayedRank>> weeks = scoreRepository.findPlayedRanks(request.userId(),
                request.category().getId(), daysAgo(7 * MissionPace.WEEKS_BACK)).stream()
                .collect(Collectors.groupingBy(PlayedRank::getWeek)).values();
        if (weeks.size() < MissionPace.MIN_WEEKS_BACK)
            return MissionBuilderService.failBuild("too-few-active-weeks");
        double share = switch (request.band()) {
            case easy -> 0.75;
            case medium -> 0.55;
            case hard -> 0.30;
            case extreme -> 0.05;
        };
        return IntStream.iterate(1, rank -> rank <= MAX_RANK, rank -> rank + (rank < 10 ? 1 : rank < 100 ? 5 : 25))
                .filter(rank -> usualNewTops(weeks, rank, share) > 0)
                .mapToObj(rank -> MissionTarget.of(request.band(),
                        mission -> mission.targetRank(rank).targetCount(usualNewTops(weeks, rank, share))))
                .findFirst()
                .orElseGet(() -> MissionBuilderService.failBuild("no-rank-you-usually-reach"));
    }

    private static int usualNewTops(Collection<List<PlayedRank>> weeks, int rank, double share) {
        return MissionPace.reachedIn(share, weeks.stream()
                .map(week -> (int) week.stream().filter(played -> played.isNewTop(rank)).count())
                .sorted(Comparator.reverseOrder())
                .toList());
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
        List<Long> nearest = skillRepository.findNearestUserIds(request.category().getId(), request.userId(),
                request.skillLevel(), clanmate ? CLANMATE_REACH : PASS_REACH, clanmate,
                ClanRefCache.clanmateIds(request.userId()), CANDIDATES);
        Map<Long, Integer> passes = nearest.isEmpty() ? Map.of() : usualPasses(request, nearest);
        List<User> ahead = passes.isEmpty() ? List.of()
                : scoreRepository.findPlayersAheadOnMaps(request.userId(), request.category().getId(),
                        passes.keySet(), MIN_MAPS_AHEAD);
        if (ahead.isEmpty())
            return MissionBuilderService.failBuild("nobody-ahead-you-usually-pass");
        User target = ahead.get(request.rng().nextInt(ahead.size()));
        return MissionTarget.of(request.band(),
                mission -> mission.targetPlayer(target).targetCount(passes.get(target.getId())));
    }

    private Map<Long, Integer> usualPasses(MissionRequest request, List<Long> playerIds) {
        boolean daily = request.draw().pool() == MissionPool.daily;
        double share = switch (request.band()) {
            case easy -> 0.75;
            case medium -> 0.50;
            case hard -> 0.20;
            case extreme -> 0.05;
        };
        return scoreRepository.findUsualPasses(request.userId(), request.category().getId(), playerIds,
                daysAgo(daily ? PASS_DAYS : 7 * MissionPace.WEEKS_BACK), Duration.ofDays(daily ? 1 : 7).toSeconds(),
                MissionPace.MIN_WEEKS_BACK, share).stream()
                .collect(Collectors.toMap(PassCount::getUserId, PassCount::getMaps));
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

    private List<Score> bestOlderThan(MissionRequest request, int days) {
        return scoreRepository
                .findActiveByUserAndCategoryOlderThan(request.userId(), request.category().getId(), daysAgo(days))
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
