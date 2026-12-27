package com.accsaber.backend.service.clan;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

import org.springframework.stereotype.Component;

import com.accsaber.backend.config.ClanProperties;
import com.accsaber.backend.model.entity.clan.Clan;
import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionProgressAxis;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionTrigger;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.service.mission.MissionAssignmentContext;
import com.accsaber.backend.service.mission.MissionAssignmentService;
import com.accsaber.backend.service.mission.MissionBuilderService;
import com.accsaber.backend.service.mission.MissionDraw;
import com.accsaber.backend.service.mission.MissionPlayTargets;
import com.accsaber.backend.service.mission.MissionPoolCache;
import com.accsaber.backend.service.mission.MissionRowFactory;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class ClanMissionOpener {

    private final UserMissionRepository userMissionRepository;
    private final MissionAssignmentService missionAssignmentService;
    private final MissionBuilderService builderService;
    private final MissionPlayTargets playTargets;
    private final MissionRowFactory rowFactory;
    private final ClanProperties clanProperties;

    record Opening(Clan clan, MissionTemplate template, List<Long> members, Instant expiresAt, Random rng,
            Item reward) {
    }

    boolean open(Opening opening) {
        return opening.template().isPerMember() ? openPerMember(opening) : openPooled(opening);
    }

    private boolean openPooled(Opening opening) {
        MissionTemplate template = opening.template();
        int contributors = countPossibleContributors(template.getType(), opening.members());
        if (contributors == 0) {
            return false;
        }
        double factor = headcountShare(contributors);
        UserMission mission = rowFactory.build(null, template, null);
        mission.setClan(opening.clan());
        mission.setItemReward(opening.reward());
        mission.setExpiresAt(opening.expiresAt());
        mission.setTargetCount(scaled(mission.getTargetCount(), factor));
        mission.setTargetXp(scaled(mission.getTargetXp(), factor));
        if (template.getType().getAxis() == MissionProgressAxis.AP && mission.getTargetAp() != null) {
            mission.setTargetAp(mission.getTargetAp() * factor);
        }
        userMissionRepository.save(mission);
        return true;
    }

    private int countPossibleContributors(MissionType type, List<Long> members) {
        if (type.getTrigger() == MissionTrigger.PLAY) {
            return playTargets.countPlayersRecording(members);
        }
        return type == MissionType.SNIPE_CLANMATE_ANY_MAP && members.size() < 2 ? 0 : members.size();
    }

    private boolean openPerMember(Opening opening) {
        MissionTemplate template = opening.template();
        MissionPoolCache cache = MissionPoolCache.empty();
        List<UserMission> rows = new ArrayList<>();
        for (Long userId : opening.members()) {
            UserMission row = buildMemberRow(userId, template, opening.expiresAt(), opening.rng(), cache);
            if (row != null) {
                rows.add(row);
            }
        }
        if (rows.isEmpty()) {
            return false;
        }
        int clears = (int) Math.ceil(clanProperties.getMissionClears() * headcountShare(opening.members().size()));
        UserMission parent = userMissionRepository.save(UserMission.builder()
                .template(template)
                .pool(MissionPool.clan)
                .clan(opening.clan())
                .targetCount(Math.min(rows.size(), clears))
                .xpReward(template.getFixedXp() != null ? template.getFixedXp() : 0)
                .itemReward(opening.reward())
                .expiresAt(opening.expiresAt())
                .build());
        for (UserMission row : rows) {
            row.setClan(opening.clan());
            row.setParentMission(parent);
        }
        userMissionRepository.saveAll(rows);
        return true;
    }

    UserMission buildMemberRow(Long userId, MissionTemplate template, Instant expiresAt, Random rng,
            MissionPoolCache cache) {
        MissionAssignmentContext context = missionAssignmentService.contextFor(userId);
        if (context.activeCategories().isEmpty()) {
            return null;
        }
        UserMission row = builderService.pickAndBuild(
                new MissionDraw(context, expiresAt, MissionPool.clan, rng, cache, null), List.of(template),
                new HashSet<>());
        if (row != null) {
            row.setItemReward(null);
        }
        return row;
    }

    private double headcountShare(int members) {
        return members / clanProperties.getRosterReferenceMembers();
    }

    private static Integer scaled(Integer value, double factor) {
        return value == null ? null : (int) Math.ceil(value * factor);
    }
}
