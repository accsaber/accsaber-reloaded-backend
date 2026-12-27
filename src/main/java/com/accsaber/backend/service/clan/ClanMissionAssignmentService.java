package com.accsaber.backend.service.clan;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.accsaber.backend.config.ClanProperties;
import com.accsaber.backend.model.entity.chat.ChatEvent;
import com.accsaber.backend.model.entity.clan.Clan;
import com.accsaber.backend.model.entity.clan.ClanMember;
import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.repository.clan.ClanMemberRepository;
import com.accsaber.backend.repository.clan.ClanRepository;
import com.accsaber.backend.repository.mission.MissionTemplateRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.service.mission.MissionAssignmentService;
import com.accsaber.backend.service.mission.MissionBuilderService;
import com.accsaber.backend.service.mission.MissionPoolCache;
import com.accsaber.backend.service.mission.MissionRolloverService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class ClanMissionAssignmentService {

    private final ClanRepository clanRepository;
    private final ClanMemberRepository memberRepository;
    private final MissionTemplateRepository templateRepository;
    private final UserMissionRepository userMissionRepository;
    private final MissionAssignmentService missionAssignmentService;
    private final MissionBuilderService builderService;
    private final ClanMissionOpener opener;
    private final MissionRolloverService rolloverService;
    private final ClanProperties clanProperties;
    private final TransactionTemplate transactionTemplate;
    private final ClanChatChannel clanChatChannel;
    @Qualifier("backfillExecutor")
    private final Executor backfillExecutor;

    @Transactional
    public int expireStale() {
        return userMissionRepository.expireStaleClanMissions(Instant.now());
    }

    public List<UUID> clansWithoutMissions() {
        Instant now = Instant.now();
        return userMissionRepository.findClanIdsWithoutCurrentMissions(now,
                now.minus(clanProperties.getFirstMissionDelay()));
    }

    @Transactional
    public int fill(UUID clanId) {
        Clan clan = clanRepository.findByIdAndActiveTrue(clanId).orElse(null);
        List<MissionTemplate> templates = templateRepository.findByPoolAndActiveTrue(MissionPool.clan);
        if (clan == null || templates.isEmpty()) {
            return 0;
        }
        Instant expiresAt = rolloverService.nextRollover(MissionPool.clan, Instant.now());
        List<Long> members = memberRepository.findOpenUserIds(clanId);
        Random rng = new Random();
        Item crate = missionAssignmentService.activeCrateSentinel();
        Set<UUID> tried = new HashSet<>();
        int opened = 0;
        while (opened < clanProperties.getMissionSlots()) {
            MissionTemplate template = builderService.weightedPickExcluding(templates, rng, tried);
            if (template == null) {
                break;
            }
            tried.add(template.getId());
            Item reward = builderService.rollCrateDrop(template, rng, crate);
            if (opener.open(new ClanMissionOpener.Opening(clan, template, members, expiresAt, rng, reward))) {
                opened++;
            }
        }
        if (opened > 0) {
            clanChatChannel.announce(clan, ChatNotice.of(ChatEvent.missions_refreshed));
        }
        return opened;
    }

    public void fillMemberRowsAsync(Long userId) {
        backfillExecutor.execute(() -> {
            try {
                transactionTemplate.executeWithoutResult(status -> fillMemberRows(userId));
            } catch (Exception e) {
                log.warn("Clan mission fill on login failed for user {}: {}", userId, e.getMessage());
            }
        });
    }

    private void fillMemberRows(Long userId) {
        ClanMember membership = memberRepository.findOpenByUserId(userId).orElse(null);
        if (membership == null) {
            return;
        }
        Random rng = new Random();
        MissionPoolCache cache = MissionPoolCache.empty();
        for (UserMission parent : userMissionRepository.findPerMemberParentsMissing(membership.getClan().getId(),
                userId, Instant.now())) {
            UserMission row = opener.buildMemberRow(userId, parent.getTemplate(), parent.getExpiresAt(), rng, cache);
            if (row != null) {
                row.setClan(parent.getClan());
                row.setParentMission(parent);
                userMissionRepository.save(row);
            }
        }
    }
}
