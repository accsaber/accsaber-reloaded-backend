package com.accsaber.backend.service.clan;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

import org.springframework.stereotype.Component;

import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository.MissionCycle;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.score.ScoreRepository.ScoreCycle;
import com.accsaber.backend.service.mission.MissionPace;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class ClanPace {

    private static final Duration WEEK = Duration.ofDays(7);
    private static final int WEEKS = 4;
    private static final double USUAL_SHARE = 0.8;
    private static final double PASSES_PER_PB = 0.4;
    private static final double CLEARING_MEMBERS = 0.6;
    private static final double SAME_DAY_MEMBERS = 0.3;

    private final ScoreRepository scoreRepository;
    private final PlayRepository playRepository;
    private final UserMissionRepository userMissionRepository;

    private record Weeks(List<Long> members, Instant since, Instant until) {

        static Weeks before(Instant expiresAt, List<Long> members) {
            Instant until = expiresAt.minus(WEEK);
            return new Weeks(members, until.minus(WEEK.multipliedBy(WEEKS)), until);
        }
    }

    OptionalInt target(MissionTemplate template, List<Long> members, Instant expiresAt) {
        Weeks weeks = Weeks.before(expiresAt, members);
        EventMissionTargets settings = template.getEventTargets();
        double target = switch (template.getType()) {
            case SCORES_N -> USUAL_SHARE * scores(weeks, settings.categoryId(), ScoreCycle::getPbs);
            case PLAY_N_MAPS -> USUAL_SHARE * scores(weeks, settings.categoryId(), ScoreCycle::getPlays);
            case SNIPE_CLANMATE_ANY_MAP -> PASSES_PER_PB * scores(weeks, settings.categoryId(), ScoreCycle::getPbs);
            case MEMBERS_PLAY_MAP_N -> sameDayMembers(scores(weeks, null, ScoreCycle::getPlayers));
            case XP_IN_WINDOW -> USUAL_SHARE * (scores(weeks, settings.categoryId(), ScoreCycle::getXp)
                    + missions(weeks, MissionCycle::getXp));
            case MISSIONS_COMPLETE_N -> USUAL_SHARE * missions(weeks, MissionCycle::getClears);
            case DISTINCT_MAPS_N, STALE_PB_N -> USUAL_SHARE * untouchedMaps(weeks, settings);
            case PLAYTIME_IN_WINDOW -> 60 * Math.rint(USUAL_SHARE * minutes(weeks, settings.categoryId()));
            default -> 0;
        };
        return target > 0 ? OptionalInt.of((int) Math.max(1, Math.round(target))) : OptionalInt.empty();
    }

    OptionalInt memberClears(List<Long> members, Instant expiresAt) {
        double players = scores(Weeks.before(expiresAt, members), null, ScoreCycle::getPlayers);
        return players > 0 ? OptionalInt.of((int) Math.ceil(CLEARING_MEMBERS * players)) : OptionalInt.empty();
    }

    private static double sameDayMembers(double players) {
        return Math.max(SAME_DAY_MEMBERS * players, Math.min(2, players));
    }

    private double scores(Weeks weeks, UUID categoryId, ToDoubleFunction<ScoreCycle> amount) {
        return MissionPace.usual(scoreRepository.findCycles(weeks.members(), categoryId, weeks.since(),
                weeks.until(), WEEK.toSeconds()), amount);
    }

    private double missions(Weeks weeks, ToDoubleFunction<MissionCycle> amount) {
        return MissionPace.usual(userMissionRepository.findWeeklyClears(weeks.members(), weeks.since(),
                weeks.until()), amount);
    }

    private double untouchedMaps(Weeks weeks, EventMissionTargets settings) {
        return MissionPace.usual(scoreRepository.findWeeklyUntouchedMaps(weeks.members(),
                Boolean.TRUE.equals(settings.requirePb()), settings.days(), weeks.since(), weeks.until()),
                Long::doubleValue);
    }

    private double minutes(Weeks weeks, UUID categoryId) {
        return MissionPace.usual(playRepository.findCycles(weeks.members(), categoryId, weeks.since(),
                weeks.until(), WEEK.toSeconds()), week -> week.getSeconds() / 60);
    }
}
