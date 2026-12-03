package com.accsaber.backend.service.webhook;

import static com.accsaber.backend.model.entity.webhook.WebhookTargetType.campaign;
import static com.accsaber.backend.model.entity.webhook.WebhookTargetType.clan;
import static com.accsaber.backend.model.entity.webhook.WebhookTargetType.map;
import static com.accsaber.backend.model.entity.webhook.WebhookTargetType.player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import com.accsaber.backend.model.dto.response.clan.ClanFeedBroadcast;
import com.accsaber.backend.model.dto.response.clan.ClanLeveledUpResponse;
import com.accsaber.backend.model.dto.response.clan.ClanMemberChangeResponse;
import com.accsaber.backend.model.dto.response.clan.ClanMissionCompletedResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarHitResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarResponse;
import com.accsaber.backend.model.dto.response.clan.PublicClanResponse;
import com.accsaber.backend.model.dto.response.common.ApplicationRef;
import com.accsaber.backend.model.dto.response.common.MapDifficultyRef;
import com.accsaber.backend.model.dto.response.webhook.MapCommentResponse;
import com.accsaber.backend.model.dto.response.common.PlayerRef;
import com.accsaber.backend.model.dto.response.mission.MissionCompletedResponse;
import com.accsaber.backend.model.dto.response.score.ScoreResponse;
import com.accsaber.backend.model.dto.response.webhook.MapStatusChangeResponse;
import com.accsaber.backend.model.dto.response.webhook.MapVoteCastResponse;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.model.entity.webhook.WebhookTargetType;
import com.accsaber.backend.model.event.ChatMessageEvent;
import com.accsaber.backend.model.event.ClanFeedEvent;
import com.accsaber.backend.model.event.CrateOpenedEvent;
import com.accsaber.backend.model.event.MapDifficultyStatusChangedEvent;
import com.accsaber.backend.model.event.MapVoteCastEvent;
import com.accsaber.backend.model.event.MarketListingEvent;
import com.accsaber.backend.model.event.MilestoneCompletedEvent;
import com.accsaber.backend.model.event.MissionCompletedEvent;
import com.accsaber.backend.model.event.NotificationCreatedEvent;
import com.accsaber.backend.model.event.PlayerBannedEvent;
import com.accsaber.backend.model.event.ScoreSubmittedEvent;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.clan.ClanRefCache;
import com.accsaber.backend.service.infra.AfterCommit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookEventListener {

    private static final Set<MapDifficultyStatus> PUBLIC_STATUSES = Set.of(MapDifficultyStatus.SUGGESTED,
            MapDifficultyStatus.QUEUE, MapDifficultyStatus.QUALIFIED, MapDifficultyStatus.RANKED);

    private final WebhookPublisher publisher;
    private final UserRepository userRepository;
    private final MapDifficultyRepository mapDifficultyRepository;
    private final TransactionTemplate transactionTemplate;
    private final DiscordNotificationRelay discordRelay;
    private final ChatRelayPublisher chatRelays;
    @Qualifier("taskExecutor")
    private final Executor taskExecutor;

    @Async("taskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onScoreSubmitted(ScoreSubmittedEvent event) {
        ScoreResponse score = event.score();
        if (score == null || score.isPartial() || !score.isActive()) {
            return;
        }
        List<String> targets = new ArrayList<>(List.of(player.key(score.getUserId()),
                map.key(score.getMapDifficultyId())));
        addClan(targets, score.getClan());
        publisher.publish(WebhookEvent.SCORE_SUBMITTED, targets, () -> score);
    }

    @Async("taskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMilestoneCompleted(MilestoneCompletedEvent event) {
        publisher.publish(WebhookEvent.MILESTONE_COMPLETED, players(event.payload().getPlayer()), event::payload);
    }

    @Async("taskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMissionCompleted(MissionCompletedEvent event) {
        MissionCompletedResponse mission = event.payload();
        List<String> targets = new ArrayList<>(List.of(player.key(mission.getUserId())));
        addClan(targets, mission.getUserClan());
        publisher.publish(WebhookEvent.MISSION_COMPLETED, targets, () -> mission);
    }

    @Async("taskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCrateOpened(CrateOpenedEvent event) {
        publisher.publish(WebhookEvent.CRATE_OPENED, players(event.payload().player()), event::payload);
    }

    @Async("taskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMarketListingEvent(MarketListingEvent event) {
        WebhookEvent type = switch (event.type()) {
            case "bid" -> WebhookEvent.MARKET_LISTING_BID;
            case "extended" -> WebhookEvent.MARKET_LISTING_EXTENDED;
            case "sold" -> WebhookEvent.MARKET_LISTING_SOLD;
            default -> WebhookEvent.MARKET_LISTING_CLOSED;
        };
        publisher.publish(type, players(event.seller(), event.actor()), () -> event);
    }

    @Async("taskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onNotificationCreated(NotificationCreatedEvent event) {
        publisher.publish(WebhookEvent.NOTIFICATION_CREATED, List.of(player.key(event.userId())),
                event::notification, match -> event.userId().equals(match.userId()));
        discordRelay.relay(event);
    }

    @Async("taskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onChatMessage(ChatMessageEvent event) {
        WebhookEvent type = event.webhookEvent();
        if (type == null || event.edited()) {
            return;
        }
        chatRelays.publish(event);
        WebhookTargetType room = switch (type) {
            case CLAN_CHAT_MESSAGE -> clan;
            case MAP_COMMENT_CREATED -> map;
            default -> campaign;
        };
        ApplicationRef author = event.message().application();
        publisher.publish(type, List.of(room.key(event.channelId())),
                () -> type == WebhookEvent.MAP_COMMENT_CREATED ? mapComment(event) : event.message(),
                match -> (author == null || !author.id().equals(match.applicationId()))
                        && event.participant().test(match.userId()));
    }

    private MapCommentResponse mapComment(ChatMessageEvent event) {
        return transactionTemplate.execute(status -> new MapCommentResponse(
                MapDifficultyRef.of(mapDifficultyRepository.findById(event.channelId()).orElse(null)),
                event.message()));
    }

    @Async("taskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onClanFeed(ClanFeedEvent event) {
        ClanFeedBroadcast frame = event.payload();
        switch (frame.type()) {
            case war -> publish(WebhookEvent.CLAN_WAR_UPDATED, clans(event.clanIds()), frame);
            case hit -> onHit(event.clanIds(), frame);
            case war_declared -> publish(WebhookEvent.CLAN_WAR_DECLARED, warClans(frame), frame);
            case war_ended -> publish(WebhookEvent.CLAN_WAR_ENDED, warClans(frame), frame);
            case clan_founded -> publish(WebhookEvent.CLAN_FOUNDED, List.of(), frame);
            case alliance_formed -> publish(WebhookEvent.CLAN_ALLIANCE_FORMED, listedClans(frame), frame);
            case alliance_ended -> publish(WebhookEvent.CLAN_ALLIANCE_ENDED, listedClans(frame), frame);
            case rival_declared -> publish(WebhookEvent.CLAN_RIVAL_DECLARED, listedClans(frame), frame);
            case season_closed -> publish(WebhookEvent.CLAN_SEASON_CLOSED, List.of(), frame);
            case member_joined -> publish(WebhookEvent.CLAN_MEMBER_JOINED, member(frame), frame);
            case member_left -> publish(WebhookEvent.CLAN_MEMBER_LEFT, member(frame), frame);
            case leveled_up -> publish(WebhookEvent.CLAN_LEVELED_UP,
                    List.of(clan.key(((ClanLeveledUpResponse) frame.data()).clan().id())), frame);
            case mission_completed -> publish(WebhookEvent.CLAN_MISSION_COMPLETED,
                    List.of(clan.key(((ClanMissionCompletedResponse) frame.data()).clan().id())), frame);
            case war_break -> {
            }
        }
    }

    @Async("taskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPlayerBanned(PlayerBannedEvent event) {
        publisher.publish(WebhookEvent.PLAYER_BANNED, List.of(player.key(event.userId())),
                () -> userRepository.findById(event.userId()).map(ClanRefCache::playerRef).orElse(null));
    }

    @EventListener
    public void onMapStatusChanged(MapDifficultyStatusChangedEvent event) {
        try {
            MapDifficulty difficulty = event.difficulty();
            boolean rejected = difficulty.getDeactivatedAt() != null;
            List<String> targets = List.of(map.key(difficulty.getId()));
            if ((!rejected && !PUBLIC_STATUSES.contains(difficulty.getStatus()))
                    || !publisher.wanted(WebhookEvent.MAP_STATUS_CHANGED, targets)) {
                return;
            }
            MapStatusChangeResponse change = new MapStatusChangeResponse(MapDifficultyRef.of(difficulty),
                    difficulty.getStatus(), rejected, rejected ? difficulty.getDeactivationReason() : null);
            AfterCommit.run(() -> taskExecutor.execute(
                    () -> publisher.publish(WebhookEvent.MAP_STATUS_CHANGED, targets, () -> change)));
        } catch (RuntimeException e) {
            log.error("Could not queue the map status webhook: {}", e.getMessage());
        }
    }

    @EventListener
    public void onMapVoteCast(MapVoteCastEvent event) {
        try {
            List<String> targets = List.of(map.key(event.difficulty().getId()));
            if (!publisher.wanted(WebhookEvent.MAP_VOTE_CAST, targets)) {
                return;
            }
            MapVoteCastResponse cast = new MapVoteCastResponse(MapDifficultyRef.of(event.difficulty()),
                    event.vote(), event.reason(), event.updated(), event.rating());
            AfterCommit.run(() -> taskExecutor.execute(
                    () -> publisher.publish(WebhookEvent.MAP_VOTE_CAST, targets, () -> cast)));
        } catch (RuntimeException e) {
            log.error("Could not queue the map vote webhook: {}", e.getMessage());
        }
    }

    private void onHit(List<UUID> clanIds, ClanFeedBroadcast frame) {
        ClanWarHitResponse hit = (ClanWarHitResponse) frame.data();
        List<String> targets = clans(clanIds);
        targets.add(player.key(hit.attacker().id()));
        if (hit.victim() != null) {
            targets.add(player.key(hit.victim().id()));
        }
        publish(WebhookEvent.CLAN_WAR_HIT, targets, frame);
        if (hit.broke()) {
            publish(WebhookEvent.CLAN_WAR_BREAK, targets, frame);
        }
    }

    private void publish(WebhookEvent type, Collection<String> targets, ClanFeedBroadcast frame) {
        publisher.publish(type, targets, frame::data);
    }

    private static List<String> warClans(ClanFeedBroadcast frame) {
        return clans(((ClanWarResponse) frame.data()).clanIds());
    }

    private static List<String> member(ClanFeedBroadcast frame) {
        ClanMemberChangeResponse change = (ClanMemberChangeResponse) frame.data();
        return List.of(clan.key(change.clan().id()), player.key(Long.valueOf(change.player().id())));
    }

    private static List<String> listedClans(ClanFeedBroadcast frame) {
        return ((List<?>) frame.data()).stream()
                .map(ref -> clan.key(((PublicClanResponse) ref).id()))
                .toList();
    }

    private static List<String> clans(List<UUID> clanIds) {
        List<String> targets = new ArrayList<>();
        clanIds.forEach(id -> targets.add(clan.key(id)));
        return targets;
    }

    public static List<String> players(PlayerRef... refs) {
        List<String> targets = new ArrayList<>();
        for (PlayerRef ref : refs) {
            if (ref != null) {
                targets.add(player.key(ref.id()));
                addClan(targets, ref.clan());
            }
        }
        return targets;
    }

    private static void addClan(List<String> targets, PublicClanResponse ref) {
        if (ref != null) {
            targets.add(clan.key(ref.id()));
        }
    }
}
