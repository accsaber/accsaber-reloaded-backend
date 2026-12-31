package com.accsaber.backend.service.mission;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.dto.response.mission.MissionResponse;
import com.accsaber.backend.model.entity.Category;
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
        UserMission built = mission.getPool() == MissionPool.daily
                ? rollInBand(draw, cache.daily(), templates -> builderService.pickAndBuild(draw, templates, Set.of()))
                : rollWeekly(draw);
        if (built == null) {
            throw new ConflictException("There's no other mission for you right now. You keep this one and your reroll");
        }
        return built;
    }

    private UserMission rollWeekly(MissionDraw draw) {
        List<Category> categories = new ArrayList<>(draw.ctx().activeCategories());
        Collections.shuffle(categories, draw.rng());
        return categories.stream()
                .map(category -> rollInBand(draw, draw.cache().weekly(),
                        templates -> builderService.pickAndBuildForCategory(draw, templates, category, null)))
                .filter(Objects::nonNull)
                .findFirst().orElse(null);
    }

    private static UserMission rollInBand(MissionDraw draw, List<MissionTemplate> pool,
            Function<List<MissionTemplate>, UserMission> roll) {
        List<MissionTemplate> templates = new ArrayList<>(pool);
        UserMission built = roll.apply(templates);
        while (built != null && built.getBand() != draw.forcedBand()) {
            templates.remove(built.getTemplate());
            built = templates.isEmpty() ? null : roll.apply(templates);
        }
        return built;
    }
}
