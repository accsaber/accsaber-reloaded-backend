package com.accsaber.backend.service.mission;

import java.util.Arrays;
import java.util.List;

import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.mission.MissionTrigger;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.event.PlaySubmittedEvent;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class MissionPlayListener {

    private static final List<MissionType> PLAY_TYPES = Arrays.stream(MissionType.values())
            .filter(type -> type.getTrigger() == MissionTrigger.PLAY)
            .toList();

    private final MapDifficultyRepository mapDifficultyRepository;
    private final UserMissionRepository userMissionRepository;
    private final MissionPlayEvaluator evaluator;
    private final MissionProgressService progressService;

    @Async("taskExecutor")
    @EventListener
    @Transactional
    public void onPlaySubmitted(PlaySubmittedEvent event) {
        Play play = event.play();
        mapDifficultyRepository.findByIdAndActiveTrueWithCategory(play.getMapDifficultyId())
                .filter(difficulty -> difficulty.getStatus() == MapDifficultyStatus.RANKED)
                .map(difficulty -> new MissionPlayEvaluator.Played(play, difficulty, event.pb()))
                .ifPresent(played -> {
                    userMissionRepository.findActiveByUserForUpdate(play.getUserId(), PLAY_TYPES);
                    progressService.creditAll(play.getUserId(), MissionTrigger.PLAY, play.getEndedAt(),
                            mission -> credit(mission, played));
                });
    }

    private double credit(UserMission mission, MissionPlayEvaluator.Played played) {
        if (evaluator.breaksStreak(mission, played)) {
            mission.setProgressCount(0);
        }
        return evaluator.evaluate(mission, played);
    }
}
