package com.accsaber.backend.service.mission;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.dto.response.map.PublicMapDifficultyResponse;
import com.accsaber.backend.model.dto.response.mission.EventResponse;
import com.accsaber.backend.model.dto.response.mission.MissionContributorResponse;
import com.accsaber.backend.model.dto.response.mission.MissionResponse;
import com.accsaber.backend.model.dto.response.mission.PluginMissionResponse;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.mission.Event;
import com.accsaber.backend.model.entity.mission.MissionContribution;
import com.accsaber.backend.model.entity.mission.MissionProgressAxis;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.service.clan.ClanRefCache;
import com.accsaber.backend.service.item.ItemMapper;
import com.accsaber.backend.service.map.MapService;
import com.accsaber.backend.util.MissionDescriptionRenderer;
import com.accsaber.backend.util.Rounding;

public final class MissionMapper {

    private MissionMapper() {
    }

    public static MissionResponse from(UserMission m) {
        return from(m, SharedContext.EMPTY);
    }

    public static MissionResponse from(UserMission m, SharedContext sharedContext) {
        MissionTemplate template = m.getTemplate();
        boolean community = m.isCommunity();
        Event event = community ? template.getEvent() : null;
        return PluginMissionResponse.builder()
                .id(m.getId())
                .parentMissionId(m.getParentMission() != null ? m.getParentMission().getId() : null)
                .perMember(isPerMemberParent(m) ? Boolean.TRUE : null)
                .code(community ? template.getCode() : null)
                .week(community ? template.weekOf(event) : null)
                .endsWithWeek(community ? Boolean.valueOf(template.getCompletableUntil() != null)
                        : template.isClan() ? Boolean.TRUE : null)
                .name(template.getName())
                .description(renderDescription(m))
                .type(template.getType().name())
                .pool(m.getPool().name())
                .status(m.getStatus().name())
                .band(m.getBand() != null ? m.getBand().name() : null)
                .categoryId(m.getCategory() != null ? m.getCategory().getId() : null)
                .categoryCode(m.getCategory() != null ? m.getCategory().getCode() : null)
                .targetMapDifficultyId(m.getTargetMapDifficulty() != null
                        ? m.getTargetMapDifficulty().getId() : null)
                .targetMap(targetMap(m.getTargetMapDifficulty()))
                .targetPlayer(m.getTargetPlayer() != null ? ClanRefCache.playerRef(m.getTargetPlayer()) : null)
                .targetPlayerId(m.getTargetPlayer() != null
                        ? String.valueOf(m.getTargetPlayer().getId()) : null)
                .targetPlayerName(m.getTargetPlayer() != null
                        ? m.getTargetPlayer().getName() : null)
                .targetAcc(roundAcc(m.getTargetAcc()))
                .targetAp(roundAp(m.getTargetAp()))
                .targetScore(m.getTargetScore())
                .targetCount(countTarget(template.getType(), m.getTargetCount(), m.getTargetAp()))
                .targetXp(m.getTargetXp())
                .targetThresholdAp(roundAp(m.getTargetThresholdAp()))
                .targetStreak(m.getTargetStreak())
                .noteTarget(m.getNoteTarget())
                .targetRankedAfter(template.getEventTargets() != null
                        ? template.getEventTargets().rankedAfter() : null)
                .targetRankedBefore(m.getTargetRankedBefore())
                .targetCuratedOnly(m.getTargetCuratedOnly())
                .progressCount(countProgress(template.getType(), m.getProgressCount(), m.getProgressAp()))
                .progressAp(roundProgressAp(m.getProgressAp()))
                .progressValue(progressValue(template.getType(), m.getProgressCount(), m.getProgressAp()))
                .targetValue(targetValue(template.getType(), m.getTargetCount(), m.getTargetXp(),
                        m.getTargetAp()))
                .xpReward(m.getXpReward())
                .clanXpReward(sharedContext.clanReward(m).clanXp())
                .standingReward(sharedContext.clanReward(m).standing())
                .itemReward(m.getItemReward() != null ? ItemMapper.toItemResponse(m.getItemReward()) : null)
                .contributors(sharedContext.contributors(m))
                .yourContribution(sharedContext.yourContribution(m))
                .assignedAt(m.getAssignedAt())
                .expiresAt(m.getExpiresAt())
                .completedAt(m.getCompletedAt())
                .build();
    }

    public static MissionResponse fromTemplate(MissionTemplate t, Event event, Instant now, TargetContext ctx) {
        Instant unlocksAt = t.unlockInstant(event);
        Instant until = t.closeInstant(event);
        EventMissionTargets targets = t.getEventTargets();
        Category category = ctx.category(targets);
        MapDifficulty mapDifficulty = ctx.mapDifficulty(targets);
        User player = ctx.player(targets);
        return PluginMissionResponse.builder()
                .id(t.getId())
                .code(t.getCode())
                .name(t.getName())
                .description(renderTemplateDescription(t, targets, category, mapDifficulty, player))
                .type(t.getType().name())
                .pool(t.getPool().name())
                .categoryId(category != null ? category.getId() : null)
                .categoryCode(category != null ? category.getCode() : null)
                .targetMapDifficultyId(mapDifficulty != null ? mapDifficulty.getId() : null)
                .targetMap(targetMap(mapDifficulty))
                .targetPlayer(player != null ? ClanRefCache.playerRef(player) : null)
                .targetPlayerId(player != null ? String.valueOf(player.getId()) : null)
                .targetPlayerName(player != null ? player.getName() : null)
                .targetAcc(targets != null ? roundAcc(targets.acc()) : null)
                .targetAp(targets != null ? roundAp(targets.ap()) : null)
                .targetScore(targets != null ? targets.score() : null)
                .targetCount(targets != null
                        ? countTarget(t.getType(), targets.count(), targets.ap()) : null)
                .targetXp(targets != null ? targets.xp() : null)
                .targetThresholdAp(targets != null ? roundAp(targets.thresholdAp()) : null)
                .targetStreak(targets != null ? targets.streak() : null)
                .targetRankedAfter(targets != null ? targets.rankedAfter() : null)
                .targetRankedBefore(targets != null ? targets.rankedBefore() : null)
                .targetCuratedOnly(targets != null ? targets.curatedOnly() : null)
                .targetValue(targets == null ? null
                        : targetValue(t.getType(), targets.count(), targets.xp(), targets.ap()))
                .xpReward(t.getFixedXp())
                .itemReward(t.getAwardsItem() != null ? ItemMapper.toItemResponse(t.getAwardsItem()) : null)
                .unlocksAt(unlocksAt)
                .completableUntil(until)
                .endsWithWeek(t.isCommunity() ? t.getCompletableUntil() != null : null)
                .week(t.weekOf(event))
                .unlocked(!unlocksAt.isAfter(now))
                .open(t.isOpenAt(event, now))
                .repeatable(t.isRepeatable())
                .maxCompletions(t.getMaxCompletions())
                .build();
    }

    private static Integer countTarget(MissionType type, Integer targetCount, Double targetAp) {
        if (type.getAxis() == MissionProgressAxis.BINARY) {
            return null;
        }
        if (type.getAxis() != MissionProgressAxis.AP || targetCount != null || targetAp == null) {
            return displayedCount(type, targetCount);
        }
        return (int) Math.ceil(targetAp);
    }

    private static Integer countProgress(MissionType type, Integer progressCount, Double progressAp) {
        if (type.getAxis() != MissionProgressAxis.AP || progressAp == null) {
            return displayedCount(type, progressCount);
        }
        return (int) Math.floor(progressAp);
    }

    private static Integer displayedCount(MissionType type, Integer count) {
        return count == null ? null : displayed(type, count).intValue();
    }

    private static Double displayed(MissionType type, Number amount) {
        if (amount == null) {
            return null;
        }
        double value = amount.doubleValue();
        return type.getAxis() == MissionProgressAxis.SECONDS ? Math.floor(value / 60) : value;
    }

    private static Double targetValue(MissionType type, Integer targetCount, Integer targetXp,
            Double targetAp) {
        return switch (type.getAxis()) {
            case AP -> roundAp(targetAp);
            case XP -> targetXp == null ? null : (double) (targetXp);
            case COUNT, SECONDS -> displayed(type, targetCount);
            case BINARY -> null;
        };
    }

    private static Double progressValue(MissionType type, Integer progressCount, Double progressAp) {
        return switch (type.getAxis()) {
            case AP -> roundProgressAp(progressAp);
            case XP, COUNT, SECONDS -> displayed(type, progressCount);
            case BINARY -> null;
        };
    }

    private static Double roundAcc(Double acc) {
        return acc == null ? null :Rounding.round((acc * (double) (100)), 2);
    }

    private static Double roundAp(Double ap) {
        return ap == null ? null : Rounding.round(ap, 0);
    }

    private static Double roundProgressAp(Double ap) {
        return ap == null ? null : Rounding.round(ap, 2);
    }

    public static String renderDescription(UserMission m) {
        if (isPerMemberParent(m)) {
            int members = m.getTargetCount() != null ? m.getTargetCount() : 0;
            return members == 1 ? "1 member clears their own goal this week."
                    : members + " members clear their own goal this week.";
        }
        return MissionDescriptionRenderer.render(m.getTemplate().getDescription(),
                new MissionDescriptionRenderer.Values(
                        displayedCount(m.getTemplate().getType(), m.getTargetCount()), m.getTargetXp(),
                        m.getTargetAcc(), m.getTargetAp(),
                        m.getTargetScore(), m.getTargetThresholdAp(), m.getTargetStreak(),
                        m.getTemplate().getEventTargets() != null ? m.getTemplate().getEventTargets().days() : null,
                        MissionDescriptionRenderer.formatMap(m.getTargetMapDifficulty()),
                        m.getTargetPlayer() != null ? m.getTargetPlayer().getName() : null,
                        m.getCategory() != null ? m.getCategory().getName() : null,
                        m.getNoteTarget()));
    }

    private static String renderTemplateDescription(MissionTemplate t, EventMissionTargets targets,
            Category category, MapDifficulty mapDifficulty, User player) {
        return MissionDescriptionRenderer.render(t.getDescription(),
                new MissionDescriptionRenderer.Values(
                        targets != null ? displayedCount(t.getType(), targets.count()) : null,
                        targets != null ? targets.xp() : null,
                        targets != null ? targets.acc() : null,
                        targets != null ? targets.ap() : null,
                        targets != null ? targets.score() : null,
                        targets != null ? targets.thresholdAp() : null,
                        targets != null ? targets.streak() : null,
                        targets != null ? targets.days() : null,
                        MissionDescriptionRenderer.formatMap(mapDifficulty),
                        player != null ? player.getName() : null,
                        category != null ? category.getName() : null,
                        null));
    }

    public record ClanReward(Integer clanXp, Integer standing) {

        public static final ClanReward NONE = new ClanReward(null, null);
    }

    public record SharedContext(
            Map<UUID, Long> contributorsByMission,
            Map<UUID, Double> contributionByMission,
            Map<UUID, ClanReward> clanRewardsByMission) {

        public static final SharedContext EMPTY = new SharedContext(Map.of(), Map.of());

        public SharedContext(Map<UUID, Long> contributorsByMission, Map<UUID, Double> contributionByMission) {
            this(contributorsByMission, contributionByMission, Map.of());
        }

        public SharedContext withClanRewards(Map<UUID, ClanReward> clanRewards) {
            return new SharedContext(contributorsByMission, contributionByMission, clanRewards);
        }

        public ClanReward clanReward(UserMission m) {
            return clanRewardsByMission.getOrDefault(m.getId(), ClanReward.NONE);
        }

        public Long contributors(UserMission m) {
            return m.isShared() ? contributorsByMission.getOrDefault(m.getId(), 0L) : null;
        }

        public Double yourContribution(UserMission m) {
            return m.isShared()
                    ? displayed(m.getTemplate().getType(), contributionByMission.get(m.getId()))
                    : null;
        }
    }

    public record TargetContext(
            Map<UUID, Category> categories,
            Map<UUID, MapDifficulty> mapDifficulties,
            Map<Long, User> players) {

        public Category category(EventMissionTargets targets) {
            return targets != null && targets.categoryId() != null
                    ? categories.get(targets.categoryId())
                    : null;
        }

        public MapDifficulty mapDifficulty(EventMissionTargets targets) {
            return targets != null && targets.mapDifficultyId() != null
                    ? mapDifficulties.get(targets.mapDifficultyId())
                    : null;
        }

        public User player(EventMissionTargets targets) {
            return targets != null && targets.playerId() != null
                    ? players.get(targets.playerIdAsLong())
                    : null;
        }
    }

    private static PublicMapDifficultyResponse targetMap(MapDifficulty d) {
        return d == null ? null : MapService.toPublicDifficultyResponse(d);
    }

    private static boolean isPerMemberParent(UserMission m) {
        return m.getTemplate().isPerMember() && m.getParentMission() == null;
    }

    public static EventResponse toEventResponse(Event e) {
        Instant now = Instant.now();
        return EventResponse.builder()
                .id(e.getId())
                .slug(e.getSlug())
                .title(e.getTitle())
                .description(e.getDescription())
                .backgroundUrl(e.getBackgroundUrl())
                .iconUrl(e.getIconUrl())
                .startsAt(e.getStartsAt())
                .endsAt(e.getEndsAt())
                .bonusXp(e.getBonusXp())
                .bonusItems(e.getBonusItems().stream()
                        .map(ItemMapper::toItemResponse)
                        .toList())
                .active(e.isActive())
                .live(e.isLive(now))
                .currentWeek(e.currentWeek(now))
                .totalWeeks(e.totalWeeks())
                .build();
    }

    public static MissionContributorResponse toContributorResponse(MissionContribution c, long rank) {
        return MissionContributorResponse.builder()
                .rank(rank)
                .player(ClanRefCache.playerRef(c.getUser()))
                .contribution(displayed(c.getMission().getTemplate().getType(), c.getContribution()))
                .firstAt(c.getFirstAt())
                .lastAt(c.getLastAt())
                .rewardedAt(c.getRewardedAt())
                .build();
    }
}
