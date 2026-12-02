package com.accsaber.backend.service.chat;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.accsaber.backend.model.dto.response.campaign.CampaignResponse;
import com.accsaber.backend.model.dto.response.chat.ChatRelayResponse;
import com.accsaber.backend.model.dto.response.clan.PublicClanResponse;
import com.accsaber.backend.model.dto.response.common.ApplicationRef;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.chat.ChatRelay;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.clan.ClanRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.campaign.CampaignService;
import com.accsaber.backend.service.clan.ClanCosmeticService;
import com.accsaber.backend.service.clan.ClanRefCache;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class ChatRelayMapper {

    private final ApplicationRepository applicationRepository;
    private final UserRepository userRepository;
    private final ClanRepository clanRepository;
    private final ClanCosmeticService cosmeticService;
    private final CampaignService campaignService;

    List<ChatRelayResponse> toResponses(List<ChatRelay> relays) {
        Map<UUID, Application> applications = applicationRepository
                .findAllById(ids(relays, ChatRelay::getApplicationId)).stream()
                .collect(Collectors.toMap(Application::getId, Function.identity()));
        Map<Long, User> players = userRepository.findAllById(ids(relays, ChatRelay::getEnabledBy)).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        Map<UUID, PublicClanResponse> clans = cosmeticService
                .publicRefs(clanRepository.findAllById(ids(relays, ChatRelay::getClanId)));
        Map<UUID, CampaignResponse> campaigns = campaignService.findSummaries(ids(relays, ChatRelay::getCampaignId));
        return relays.stream()
                .map(relay -> new ChatRelayResponse(relay.getId(),
                        ApplicationRef.of(applications.get(relay.getApplicationId())),
                        ClanRefCache.playerRef(players.get(relay.getEnabledBy())),
                        relay.getClanId() == null ? null : clans.get(relay.getClanId()),
                        relay.getCampaignId() == null ? null : campaigns.get(relay.getCampaignId()),
                        relay.getExternalId(), relay.getLabel(), relay.getCreatedAt()))
                .toList();
    }

    private static <T> Set<T> ids(List<ChatRelay> relays, Function<ChatRelay, T> id) {
        return relays.stream().map(id).filter(Objects::nonNull).collect(Collectors.toSet());
    }
}
