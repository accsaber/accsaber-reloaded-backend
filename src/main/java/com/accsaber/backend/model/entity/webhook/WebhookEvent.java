package com.accsaber.backend.model.entity.webhook;

import static com.accsaber.backend.model.entity.webhook.WebhookTargetType.campaign;
import static com.accsaber.backend.model.entity.webhook.WebhookTargetType.clan;
import static com.accsaber.backend.model.entity.webhook.WebhookTargetType.map;
import static com.accsaber.backend.model.entity.webhook.WebhookTargetType.player;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum WebhookEvent {
    SCORE_SUBMITTED("score.submitted", false, null, player, clan, map),
    MILESTONE_COMPLETED("milestone.completed", false, null, player, clan),
    MISSION_COMPLETED("mission.completed", false, null, player, clan),
    CAMPAIGN_NODE_COMPLETED("campaign.node.completed", false, null, player, clan, campaign),
    CAMPAIGN_COMPLETED("campaign.completed", false, null, player, clan, campaign),
    CRATE_OPENED("crate.opened", true, null, player, clan),
    MARKET_LISTING_BID("market.listing.bid", true, null, player),
    MARKET_LISTING_EXTENDED("market.listing.extended", true, null, player),
    MARKET_LISTING_SOLD("market.listing.sold", true, null, player),
    MARKET_LISTING_CLOSED("market.listing.closed", true, null, player),
    CLAN_WAR_DECLARED("clan.war.declared", true, null, clan),
    CLAN_WAR_UPDATED("clan.war.updated", false, null, clan),
    CLAN_WAR_HIT("clan.war.hit", false, null, clan, player),
    CLAN_WAR_BREAK("clan.war.break", true, null, clan, player),
    CLAN_WAR_ENDED("clan.war.ended", true, null, clan),
    CLAN_FOUNDED("clan.founded", true, null),
    CLAN_ALLIANCE_FORMED("clan.alliance.formed", true, null, clan),
    CLAN_ALLIANCE_ENDED("clan.alliance.ended", true, null, clan),
    CLAN_RIVAL_DECLARED("clan.rival.declared", true, null, clan),
    CLAN_SEASON_CLOSED("clan.season.closed", true, null),
    CLAN_MISSION_COMPLETED("clan.mission.completed", true, null, clan),
    CLAN_MEMBER_JOINED("clan.member.joined", true, null, clan, player),
    CLAN_MEMBER_LEFT("clan.member.left", true, null, clan, player),
    CLAN_LEVELED_UP("clan.leveled.up", true, null, clan),
    MAP_STATUS_CHANGED("map.status.changed", true, null, map),
    MAP_COMMENT_CREATED("map.comment.created", true, null, map),
    MAP_VOTE_CAST("map.vote.cast", true, null, map),
    PLAYER_BANNED("player.banned", true, null, player),
    NOTIFICATION_CREATED("notification.created", false, ApplicationScope.NOTIFICATIONS_READ, player),
    NOTIFICATION_DISCORD("notification.discord", true, ApplicationScope.NOTIFICATIONS_RELAY),
    CLAN_CHAT_MESSAGE("clan.chat.message", false, ApplicationScope.CLANS_CHAT_READ, clan),
    CAMPAIGN_CHAT_MESSAGE("campaign.chat.message", false, ApplicationScope.CAMPAIGNS_CHAT_READ, campaign),
    CHAT_RELAY_MESSAGE("chat.relay.message", true, ApplicationScope.CHATS_RELAY);

    private static final Map<String, WebhookEvent> BY_WIRE = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(WebhookEvent::wire, Function.identity()));

    private final String wire;
    private final boolean siteWide;
    private final ApplicationScope consent;
    private final Set<WebhookTargetType> targets;

    WebhookEvent(String wire, boolean siteWide, ApplicationScope consent, WebhookTargetType... targets) {
        this.wire = wire;
        this.siteWide = siteWide;
        this.consent = consent;
        this.targets = Set.of(targets);
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    public ApplicationScope consent() {
        return consent;
    }

    public boolean allows(WebhookTargetType target) {
        return target == null ? siteWide : targets.contains(target);
    }

    @JsonCreator
    public static WebhookEvent fromWire(String value) {
        WebhookEvent event = BY_WIRE.get(value);
        if (event == null) {
            throw new IllegalArgumentException("Unknown webhook event: " + value);
        }
        return event;
    }
}
