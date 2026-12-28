package com.accsaber.backend.service.mission;

import java.util.List;
import java.util.stream.IntStream;

import org.springframework.stereotype.Component;

import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.dto.MissionNoteTarget;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.service.infra.ModifierCacheService;
import com.accsaber.backend.service.map.NoteLayoutService;
import com.accsaber.backend.service.score.PlayNotes;
import com.accsaber.backend.util.Chart;
import com.accsaber.backend.util.pattern.ChartFlow;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class MissionPlayEvaluator {

    private final NoteLayoutService noteLayoutService;
    private final ModifierCacheService modifierCacheService;

    double evaluate(UserMission mission, Played played) {
        Play play = played.play;
        if (!isInScope(mission, played) || !isCreditable(mission, play))
            return 0;
        return switch (mission.getTemplate().getType()) {
            case CUTS_115_N -> PlayNotes.count115(play.getCuts());
            case PLAYTIME_IN_WINDOW -> secondsPlayed(played);
            case NO_RESTART_STREAK_N -> isCompleted(play) ? 1 : 0;
            case MIN_CUT_ON_MAP, HALF_PB_ON_MAP, NOTE_GROUP_ACC_ON_MAP, ACC_FLOOR_ON_MAP, TRAILING_PB_ON_MAP ->
                isCompleted(play) && MissionScoreEvaluator.isOnTarget(mission, play.getMapDifficultyId())
                        && meetsNoteTarget(mission, played) ? 1 : 0;
            default -> throw new IllegalStateException(
                    "Non-play-triggered mission type reached play evaluation: " + mission.getTemplate().getType());
        };
    }

    boolean breaksStreak(UserMission mission, Played played) {
        return mission.getTemplate().getType() == MissionType.NO_RESTART_STREAK_N && isInScope(mission, played)
                && played.play.getEndType() != null && !isCompleted(played.play);
    }

    private static boolean isInScope(UserMission mission, Played played) {
        return !played.play.getEndedAt().isBefore(mission.getAssignedAt())
                && MissionScoreEvaluator.isInScope(mission, played.difficulty.getCategory().getId());
    }

    private boolean isCreditable(UserMission mission, Play play) {
        EventMissionTargets targets = mission.getTemplate().getEventTargets();
        return targets == null || !Boolean.TRUE.equals(targets.requirePass())
                || isCompleted(play) && !modifierCacheService.containsNoFail(List.of(play.getModifierIds()));
    }

    private boolean meetsNoteTarget(UserMission mission, Played played) {
        PlayNotes notes = notesOf(played);
        if (!notes.reachedTheEnd() || !notes.hasAccuracy())
            return false;
        return switch (mission.getTemplate().getType()) {
            case ACC_FLOOR_ON_MAP -> MissionScoreEvaluator.reachesTargetAcc(mission,
                    notes.lowestAccuracyAtFullMultiplier());
            case TRAILING_PB_ON_MAP -> played.pb
                    && !MissionScoreEvaluator.reachesTargetAcc(mission, notes.halftimeAccuracy());
            case MIN_CUT_ON_MAP -> targetCuts(mission, notes).allMatch(cut -> cut >= mission.getNoteTarget().cut());
            default -> targetCuts(mission, notes).average().orElseThrow() >= mission.getNoteTarget().average();
        };
    }

    private static IntStream targetCuts(UserMission mission, PlayNotes notes) {
        MissionNoteTarget target = mission.getNoteTarget();
        IntStream targeted = target.pattern() == null ? IntStream.range(target.from(), target.to())
                : IntStream.of(target.pattern().notesIn(ChartFlow.read(notes.chart())));
        return targeted.map(i -> notes.points()[i]);
    }

    private static int secondsPlayed(Played played) {
        Float finishedTime = played.play.getFinishedTime();
        Integer duration = played.difficulty.getMetadata() == null ? null
                : played.difficulty.getMetadata().getDuration();
        return finishedTime == null || duration == null ? 0 : Math.clamp(finishedTime.longValue(), 0, duration);
    }

    private static boolean isCompleted(Play play) {
        return play.getEndType() == PlayEndType.completed;
    }

    private PlayNotes notesOf(Played played) {
        if (played.notes == null) {
            Chart chart = noteLayoutService.findChart(played.difficulty.getId()).orElseThrow();
            played.notes = PlayNotes.of(played.play, chart, played.difficulty.getMaxScore());
        }
        return played.notes;
    }

    static final class Played {
        private final Play play;
        private final MapDifficulty difficulty;
        private final boolean pb;
        private PlayNotes notes;

        Played(Play play, MapDifficulty difficulty, boolean pb) {
            this.play = play;
            this.difficulty = difficulty;
            this.pb = pb;
        }
    }
}
