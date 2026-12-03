package com.accsaber.backend.service.clan;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.accsaber.backend.model.dto.response.clan.ClanLeveledUpResponse;
import com.accsaber.backend.model.dto.response.clan.ClanMemberChangeResponse;
import com.accsaber.backend.model.dto.response.clan.ClanMissionCompletedResponse;
import com.accsaber.backend.model.dto.response.clan.ClanSeasonClosedResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarHitResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarResponse;
import com.accsaber.backend.model.dto.response.clan.PublicClanResponse;
import com.accsaber.backend.model.dto.response.mission.MissionContributorResponse;
import com.accsaber.backend.model.dto.response.mission.MissionResponse;
import com.accsaber.backend.model.entity.clan.Clan;
import com.accsaber.backend.model.entity.clan.war.ClanWar;
import com.accsaber.backend.model.entity.clan.war.ClanWarHit;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.event.ClanFeedEvent;
import com.accsaber.backend.model.event.ClanLeveledUpEvent;
import com.accsaber.backend.service.clan.war.ClanWarResponses;
import com.accsaber.backend.model.dto.response.clan.ClanFeedBroadcast;
import com.accsaber.backend.model.dto.response.clan.ClanFeedType;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class ClanFeed {

    private final ClanWarResponses warResponses;
    private final ClanCosmeticService cosmeticService;
    private final ApplicationEventPublisher eventPublisher;

    public void war(ClanWar war) {
        war(war, null);
    }

    public void war(ClanWar war, ClanFeedType globalType) {
        ClanWarResponse response = warResponses.of(war);
        eventPublisher.publishEvent(new ClanFeedEvent(response.clanIds(), ClanFeedBroadcast.war(war.getId(), response)));
        if (globalType != null) {
            everyone(new ClanFeedBroadcast(globalType, war.getId(), response));
        }
    }

    public void hit(ClanWar war, ClanWarHit hit, List<UUID> rooms) {
        ClanWarHitResponse response = ClanMapper.toWarHitResponse(hit);
        eventPublisher.publishEvent(new ClanFeedEvent(rooms, ClanFeedBroadcast.hit(war.getId(), response)));
        if (hit.isBroke()) {
            everyone(new ClanFeedBroadcast(ClanFeedType.war_break, war.getId(), response));
        }
    }

    public void clans(ClanFeedType type, Clan... clans) {
        List<Clan> involved = List.of(clans);
        Map<UUID, PublicClanResponse> refs = cosmeticService.publicRefs(involved);
        everyone(new ClanFeedBroadcast(type, null, involved.stream().map(clan -> refs.get(clan.getId())).toList()));
    }

    public void missionCompleted(Clan clan, MissionResponse mission, List<MissionContributorResponse> contributors) {
        everyone(new ClanFeedBroadcast(ClanFeedType.mission_completed, null,
                new ClanMissionCompletedResponse(ref(clan), mission, contributors)));
    }

    public void member(ClanFeedType type, Clan clan, User player) {
        everyone(new ClanFeedBroadcast(type, null,
                new ClanMemberChangeResponse(ref(clan), ClanRefCache.playerRef(player))));
    }

    @EventListener
    public void onLeveledUp(ClanLeveledUpEvent event) {
        everyone(new ClanFeedBroadcast(ClanFeedType.leveled_up, null,
                new ClanLeveledUpResponse(ref(event.clan()), event.level(), event.unlocks())));
    }

    private PublicClanResponse ref(Clan clan) {
        return cosmeticService.publicRefs(List.of(clan)).get(clan.getId());
    }

    public void seasonClosed(ClanSeasonClosedResponse closed) {
        everyone(new ClanFeedBroadcast(ClanFeedType.season_closed, null, closed));
    }

    private void everyone(ClanFeedBroadcast payload) {
        eventPublisher.publishEvent(new ClanFeedEvent(List.of(), payload));
    }
}
