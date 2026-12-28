package com.accsaber.backend.service.clan;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.config.ClanProperties;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.dto.response.mission.MissionContributorResponse;
import com.accsaber.backend.model.dto.response.mission.MissionResponse;
import com.accsaber.backend.model.entity.clan.ClanStandingSource;
import com.accsaber.backend.model.entity.clan.ClanXpSource;
import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.repository.clan.ClanRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.service.mission.MissionMapper;
import com.accsaber.backend.service.mission.SharedMissionContextLoader;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ClanMissionService {

    private static final int ANNOUNCED_CONTRIBUTORS = 10;

    private final UserMissionRepository userMissionRepository;
    private final ClanRepository clanRepository;
    private final SharedMissionContextLoader sharedMissionContextLoader;
    private final ClanLevelService levelService;
    private final ClanStandingService standingService;
    private final ClanProperties clanProperties;
    private final ClanFeed clanFeed;

    public Page<MissionResponse> list(UUID clanId, boolean current, Long viewerId, Pageable pageable) {
        clanRepository.requireActive(clanId);
        Page<UserMission> page = userMissionRepository.findClanShared(clanId, current, Instant.now(), pageable);
        return new PageImpl<>(responses(page.getContent(), viewerId), page.getPageable(), page.getTotalElements());
    }

    public void announceCompletion(UUID missionId) {
        userMissionRepository.findSharedById(missionId)
                .filter(mission -> mission.getPool() == MissionPool.clan && mission.getClan() != null)
                .ifPresent(mission -> clanFeed.missionCompleted(mission.getClan(),
                        responses(List.of(mission), null).get(0),
                        sharedMissionContextLoader.contributors(missionId,
                                PageRequest.of(0, ANNOUNCED_CONTRIBUTORS)).getContent()));
    }

    private List<MissionResponse> responses(List<UserMission> missions, Long viewerId) {
        boolean seasonRunning = standingService.currentSeason().isPresent();
        Map<UUID, MissionMapper.ClanReward> rewards = missions.stream()
                .collect(Collectors.toMap(UserMission::getId, mission -> new MissionMapper.ClanReward(
                        (int) Math.round(clanXpFor(mission)),
                        seasonRunning ? (int) Math.round(standingFor(mission)) : null)));
        MissionMapper.SharedContext context = sharedMissionContextLoader.load(missions, viewerId)
                .withClanRewards(rewards);
        return missions.stream().map(mission -> MissionMapper.from(mission, context)).toList();
    }

    public Page<MissionContributorResponse> contributors(UUID clanId, UUID missionId, Pageable pageable) {
        userMissionRepository.findSharedById(missionId)
                .filter(mission -> mission.getClan() != null && mission.getClan().getId().equals(clanId))
                .orElseThrow(() -> new ResourceNotFoundException("ClanMission", missionId));
        return sharedMissionContextLoader.contributors(missionId, pageable);
    }

    @Transactional
    public void bankCompletion(UserMission mission) {
        UUID clanId = mission.getClan().getId();
        String sourceId = mission.getId().toString();
        levelService.grantXp(clanId, new ClanXpAward(clanXpFor(mission), ClanXpSource.mission, sourceId, false));
        standingService.currentSeason().ifPresent(season -> standingService.apply(season.getId(), clanId,
                standingFor(mission), ClanStandingSource.mission, sourceId));
    }

    private double clanXpFor(UserMission mission) {
        return clanProperties.getMissionXp() * mission.getTemplate().getXpMultiplier();
    }

    private double standingFor(UserMission mission) {
        return clanProperties.getMissionStanding() * mission.getTemplate().getXpMultiplier();
    }

    public double minRewardedContribution(UserMission mission) {
        MissionTemplate template = mission.getTemplate();
        if (!template.isClan() || template.isPerMember()) {
            return 0.0;
        }
        EventMissionTargets targets = template.getEventTargets();
        double target = switch (template.getType().getAxis()) {
            case XP -> Math.min(targets.xp(), mission.getTargetXp());
            case AP -> Math.min(targets.ap(), mission.getTargetAp());
            case COUNT, SECONDS -> Math.min(targets.count(), mission.getTargetCount());
            case BINARY -> 0;
        };
        return target / clanProperties.getRosterReferenceMembers() * clanProperties.getMissionMinShare();
    }
}
