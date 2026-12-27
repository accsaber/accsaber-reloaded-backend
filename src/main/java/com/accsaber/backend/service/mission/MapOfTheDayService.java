package com.accsaber.backend.service.mission;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.dto.response.mission.MapOfTheDayResponse;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.mission.MapOfTheDay;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.event.SharedMissionCompletedEvent;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.mission.MapOfTheDayRepository;
import com.accsaber.backend.repository.mission.MissionTemplateRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class MapOfTheDayService {

    private static final Duration PLAYED_WITHIN = Duration.ofDays(30);
    private static final int MIN_PLAYERS = 10;
    private static final int REPEAT_DAYS = 180;

    private final MapOfTheDayRepository mapOfTheDayRepository;
    private final UserMissionRepository userMissionRepository;
    private final MissionTemplateRepository templateRepository;
    private final MapDifficultyRepository mapDifficultyRepository;
    private final MissionRowFactory rowFactory;
    private final MissionRolloverService rolloverService;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public void rollOver() {
        Instant now = Instant.now();
        closeEnded(now);
        openToday(now);
    }

    private void closeEnded(Instant now) {
        for (UserMission mission : userMissionRepository.findEndedMapsOfTheDayForUpdate(now)) {
            if (mission.getProgressCount() == 0) {
                mission.setStatus(MissionStatus.expired);
                continue;
            }
            mission.setXpReward(xpEach(mission));
            mission.setStatus(MissionStatus.completed);
            mission.setCompletedAt(mission.getExpiresAt());
            log.info("Map of the day closed with {} players at {} XP each", mission.getProgressCount(),
                    mission.getXpReward());
            eventPublisher.publishEvent(new SharedMissionCompletedEvent(mission.getId()));
        }
        userMissionRepository.flush();
    }

    private void openToday(Instant now) {
        LocalDate day = rolloverService.dayOf(now);
        MapOfTheDay scheduled = mapOfTheDayRepository.findById(day).orElse(null);
        if (scheduled != null && scheduled.getMission() != null) {
            return;
        }
        MissionTemplate template = templateRepository.findActiveMapOfTheDay().orElse(null);
        if (template == null) {
            return;
        }
        MapDifficulty map = Optional.ofNullable(scheduled).map(MapOfTheDay::getMapDifficulty)
                .filter(MapOfTheDayService::isRanked)
                .or(() -> mapOfTheDayRepository.pickMap(day, now.minus(PLAYED_WITHIN), MIN_PLAYERS, REPEAT_DAYS)
                        .map(mapDifficultyRepository::getReferenceById))
                .orElse(null);
        if (map == null) {
            log.warn("No map of the day for {}, no ranked map had {} recent players", day, MIN_PLAYERS);
            return;
        }
        UserMission mission = rowFactory.build(null, template, null);
        mission.setTargetMapDifficulty(map);
        mission.setExpiresAt(rolloverService.nextRollover(MissionPool.daily, now));
        mapOfTheDayRepository.save(MapOfTheDay.builder().day(day).mapDifficulty(map)
                .mission(userMissionRepository.save(mission)).build());
    }

    @Transactional
    public MapOfTheDayResponse schedule(LocalDate day, UUID mapDifficultyId) {
        if (!day.isAfter(rolloverService.dayOf(Instant.now()))) {
            throw new ValidationException("day", "must be after today");
        }
        MapDifficulty map = mapDifficultyRepository.findByIdAndActiveTrueWithMapAndCategory(mapDifficultyId)
                .filter(MapOfTheDayService::isRanked)
                .orElseThrow(() -> new ValidationException("mapDifficultyId", "must be a ranked map"));
        return MapOfTheDayQueryService.toResponse(
                mapOfTheDayRepository.save(MapOfTheDay.builder().day(day).mapDifficulty(map).build()), null);
    }

    private static boolean isRanked(MapDifficulty map) {
        return map.isActive() && map.getStatus() == MapDifficultyStatus.RANKED;
    }

    static int xpEach(UserMission mission) {
        if (mission.getStatus() != MissionStatus.active) {
            return mission.getXpReward();
        }
        EventMissionTargets targets = mission.getTemplate().getEventTargets();
        return Math.min(targets.maxXp(),
                mission.getTemplate().getFixedXp() + targets.xpPerPlayer() * mission.getProgressCount());
    }
}
