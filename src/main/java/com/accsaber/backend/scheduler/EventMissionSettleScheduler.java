package com.accsaber.backend.scheduler;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.service.mission.MissionProgressService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class EventMissionSettleScheduler {

    private final UserMissionRepository userMissionRepository;
    private final MissionProgressService missionProgressService;

    @Value("${accsaber.missions.enabled:false}")
    private boolean missionsEnabled;

    @Scheduled(fixedRate = 900_000, initialDelay = 120_000)
    public void settleReachedMissions() {
        if (!missionsEnabled) {
            return;
        }
        int settled = 0;
        for (UUID missionId : userMissionRepository.findReachedEventMissionIds()) {
            try {
                missionProgressService.settleReached(missionId);
                settled++;
            } catch (Exception e) {
                log.error("Failed to settle event mission {}: {}", missionId, e.getMessage(), e);
            }
        }
        if (settled > 0) {
            log.info("Settled {} event missions", settled);
        }
    }
}
