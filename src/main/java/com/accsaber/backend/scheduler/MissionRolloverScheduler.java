package com.accsaber.backend.scheduler;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.service.mission.MapOfTheDayService;
import com.accsaber.backend.service.mission.MissionAssignmentService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class MissionRolloverScheduler {

    private final MissionAssignmentService assignmentService;
    private final MapOfTheDayService mapOfTheDayService;

    @Scheduled(cron = "${accsaber.scheduler.mission-daily-cron:0 0 4 * * *}")
    public void rollDaily() {
        rollMapOfTheDay();
        assignmentService.rolloutPool(MissionPool.daily, false);
    }

    @Scheduled(cron = "${accsaber.scheduler.mission-weekly-cron:0 5 4 * * MON}")
    public void rollWeekly() {
        assignmentService.rolloutPool(MissionPool.weekly, false);
    }

    @Scheduled(fixedDelay = 600_000, initialDelay = 120_000)
    public void rollMapOfTheDay() {
        try {
            mapOfTheDayService.rollOver();
        } catch (Exception e) {
            log.error("Map of the day rollover failed", e);
        }
    }
}
