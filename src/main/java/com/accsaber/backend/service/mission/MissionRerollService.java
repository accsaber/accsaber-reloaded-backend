package com.accsaber.backend.service.mission;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.dto.response.mission.MissionResponse;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.repository.mission.UserMissionRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class MissionRerollService {

    private static final int REROLLS_PER_WEEK = 3;
    private static final Set<MissionPool> REROLLABLE = EnumSet.of(MissionPool.daily, MissionPool.weekly);

    private final UserMissionRepository userMissionRepository;
    private final MissionAssignmentService assignmentService;
    private final MissionBuilderService builderService;
    private final MissionRolloverService rolloverService;

    @Transactional(readOnly = true)
    public int rerollsLeft(Long userId) {
        return rerollsLeft(userId, Instant.now());
    }

    @Transactional
    public MissionResponse reroll(Long userId, UUID missionId) {
        Instant now = Instant.now();
        UserMission mission = lockOpenMission(userId, missionId, now);
        if (rerollsLeft(userId, now) <= 0) {
            throw new ConflictException("You've used all your rerolls for this week");
        }
        UserMission replacement = rollAnother(mission);
        replacement.setItemReward(mission.getItemReward());
        mission.setStatus(MissionStatus.rerolled);
        return MissionMapper.from(userMissionRepository.saveAndFlush(replacement));
    }

    private int rerollsLeft(Long userId, Instant now) {
        return REROLLS_PER_WEEK
                - (int) userMissionRepository.countRerolledSince(userId, rolloverService.weekStart(now));
    }

    private UserMission lockOpenMission(Long userId, UUID missionId, Instant now) {
        return userMissionRepository.findActiveByUserForUpdate(userId, EnumSet.allOf(MissionType.class)).stream()
                .filter(m -> m.getId().equals(missionId))
                .filter(m -> REROLLABLE.contains(m.getPool()) && m.getExpiresAt().isAfter(now))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("UserMission", missionId));
    }

    private UserMission rollAnother(UserMission mission) {
        MissionPoolCache cache = assignmentService.loadPoolCache();
        MissionDraw draw = new MissionDraw(assignmentService.contextFor(mission.getUser().getId()),
                mission.getExpiresAt(), mission.getPool(), new Random(), cache, mission.getBand());
        boolean daily = mission.getPool() == MissionPool.daily;
        List<MissionTemplate> templates = (daily ? cache.daily() : cache.weekly()).stream()
                .filter(t -> t.getType() != mission.getTemplate().getType())
                .collect(Collectors.toCollection(ArrayList::new));
        while (!templates.isEmpty()) {
            UserMission built = daily
                    ? builderService.pickAndBuild(draw, templates, Set.of())
                    : builderService.pickAndBuildForCategory(draw, templates, mission.getCategory(), null);
            if (built == null) {
                break;
            }
            if (built.getBand() == mission.getBand()) {
                return built;
            }
            templates.remove(built.getTemplate());
        }
        throw new ConflictException("There's no other mission for you right now. You keep this one and your reroll");
    }
}
