package com.accsaber.backend.service.webhook;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.model.dto.response.campaign.CampaignResponse;
import com.accsaber.backend.model.dto.response.clan.PublicClanResponse;
import com.accsaber.backend.model.dto.response.common.MapDifficultyRef;
import com.accsaber.backend.model.dto.response.common.PlayerRef;
import com.accsaber.backend.model.dto.response.webhook.WebhookDeliveryResponse;
import com.accsaber.backend.model.dto.response.webhook.WebhookDeliveryState;
import com.accsaber.backend.model.dto.response.webhook.WebhookResponse;
import com.accsaber.backend.model.dto.response.webhook.WebhookTargetResponse;
import com.accsaber.backend.model.entity.campaign.CampaignStatus;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.entity.webhook.WebhookDelivery;
import com.accsaber.backend.model.entity.webhook.WebhookSubscription;
import com.accsaber.backend.model.entity.webhook.WebhookTarget;
import com.accsaber.backend.model.entity.webhook.WebhookTargetType;
import com.accsaber.backend.repository.clan.ClanRepository;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.repository.webhook.WebhookDeliveryRepository;
import com.accsaber.backend.service.campaign.CampaignService;
import com.accsaber.backend.service.clan.ClanCosmeticService;
import com.accsaber.backend.service.clan.ClanRefCache;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class WebhookMapper {

    static final int RECENT_DELIVERIES = 50;

    private final UserRepository userRepository;
    private final ClanRepository clanRepository;
    private final ClanCosmeticService cosmeticService;
    private final CampaignService campaignService;
    private final MapDifficultyRepository mapDifficultyRepository;
    private final WebhookDeliveryRepository deliveryRepository;

    @Transactional(readOnly = true)
    public List<WebhookResponse> toResponses(List<WebhookSubscription> page) {
        Targets targets = new Targets(
                userRepository.findAllById(playerIds(page)).stream()
                        .collect(Collectors.toMap(User::getId, Function.identity())),
                cosmeticService.publicRefs(
                        clanRepository.findAllById(targetIds(page, WebhookTargetType.clan, UUID::fromString))),
                campaignService.findSummaries(targetIds(page, WebhookTargetType.campaign, UUID::fromString)),
                maps(targetIds(page, WebhookTargetType.map, UUID::fromString)));
        Map<UUID, List<WebhookDeliveryState>> recent = recentDeliveries(page);
        return page.stream()
                .map(subscription -> new WebhookResponse(
                        subscription.getId(),
                        subscription.getUrl(),
                        subscription.getFormat(),
                        subscription.getEvents(),
                        targets.of(subscription.getTargets()),
                        targets.player(subscription.getUserId()),
                        subscription.isActive(),
                        subscription.getFailureStreak(),
                        recent.getOrDefault(subscription.getId(), List.of()),
                        subscription.getCreatedAt()))
                .toList();
    }

    public WebhookDeliveryResponse toResponse(WebhookDelivery delivery) {
        return new WebhookDeliveryResponse(
                delivery.getId(),
                delivery.getEventType(),
                delivery.getAttempts(),
                delivery.getLastStatus(),
                delivery.getDeliveredAt(),
                delivery.getNextAttemptAt(),
                delivery.getCreatedAt());
    }

    private Map<UUID, List<WebhookDeliveryState>> recentDeliveries(List<WebhookSubscription> page) {
        if (page.isEmpty()) {
            return Map.of();
        }
        return deliveryRepository
                .findRecentStates(page.stream().map(WebhookSubscription::getId).toList(), RECENT_DELIVERIES).stream()
                .collect(Collectors.groupingBy(row -> (UUID) row[0],
                        Collectors.mapping(row -> WebhookDeliveryState.valueOf((String) row[1]),
                                Collectors.toList())));
    }

    private Map<UUID, MapDifficultyRef> maps(Set<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return mapDifficultyRepository.findAllByIdInAndActiveTrueWithMapAndCategory(List.copyOf(ids)).stream()
                .map(MapDifficultyRef::of)
                .collect(Collectors.toMap(MapDifficultyRef::id, Function.identity()));
    }

    private static Set<Long> playerIds(List<WebhookSubscription> page) {
        return Stream.concat(
                page.stream().map(WebhookSubscription::getUserId).filter(Objects::nonNull),
                targetIds(page, WebhookTargetType.player, Long::valueOf).stream())
                .collect(Collectors.toSet());
    }

    private static <T> Set<T> targetIds(List<WebhookSubscription> page, WebhookTargetType type,
            Function<String, T> parse) {
        return page.stream()
                .flatMap(subscription -> subscription.getTargets().stream())
                .filter(target -> target.type() == type)
                .map(target -> parse.apply(target.id()))
                .collect(Collectors.toSet());
    }

    private record Targets(Map<Long, User> players, Map<UUID, PublicClanResponse> clans,
            Map<UUID, CampaignResponse> campaigns, Map<UUID, MapDifficultyRef> maps) {

        PlayerRef player(Long userId) {
            User user = userId == null ? null : players.get(userId);
            return user == null ? null : ClanRefCache.playerRef(user);
        }

        List<WebhookTargetResponse> of(Set<WebhookTarget> targets) {
            return targets.stream()
                    .sorted(Comparator.comparing(WebhookTarget::type).thenComparing(WebhookTarget::id))
                    .map(this::of)
                    .toList();
        }

        private WebhookTargetResponse of(WebhookTarget target) {
            if (target.type() == WebhookTargetType.player) {
                return new WebhookTargetResponse(target.type(), target.id(), player(Long.valueOf(target.id())), null,
                        null, null);
            }
            UUID id = UUID.fromString(target.id());
            CampaignResponse campaign = campaigns.get(id);
            return new WebhookTargetResponse(target.type(), target.id(), null, clans.get(id),
                    campaign == null || campaign.getStatus() == CampaignStatus.DRAFT ? null : campaign,
                    maps.get(id));
        }
    }
}
