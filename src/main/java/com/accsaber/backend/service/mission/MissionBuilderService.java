package com.accsaber.backend.service.mission;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.repository.user.UserRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class MissionBuilderService {

    private static final int MIN_XP_WINDOW_REWARD = 50;
    private static final Set<MissionType> UNCATEGORISED = EnumSet.of(MissionType.XP_IN_WINDOW, MissionType.SCORES_N,
            MissionType.NO_PAUSE_N, MissionType.BATCH_PLAY_N, MissionType.CUTS_115_N, MissionType.NO_RESTART_STREAK_N,
            MissionType.PLAYTIME_IN_WINDOW, MissionType.PLAY_SPECIFIC_MAP);
    private static final ThreadLocal<String> LAST_FAIL_REASON = new ThreadLocal<>();

    private final UserRepository userRepository;
    private final MissionCalibrationService calibrationService;
    private final MissionSkillService skillService;
    private final MissionTargets targets;

    public UserMission pickAndBuild(MissionDraw draw, List<MissionTemplate> pool, Set<UUID> excludeCategories) {
        if (pool.isEmpty()) {
            log.warn("Mission template pool empty pool={} forcedBand={}", draw.pool(), draw.forcedBand());
            return null;
        }
        Set<UUID> triedTemplateIds = new HashSet<>();
        List<String> attempts = log.isDebugEnabled() ? new ArrayList<>() : null;
        while (triedTemplateIds.size() < pool.size()) {
            MissionTemplate template = weightedPickExcluding(pool, draw.rng(), triedTemplateIds);
            if (template == null)
                break;
            triedTemplateIds.add(template.getId());
            Category category = pickCategoryForType(draw.ctx(), template, draw.rng(), excludeCategories);
            LAST_FAIL_REASON.remove();
            UserMission built = buildMission(draw, template, category);
            if (built != null)
                return built;
            if (attempts != null) {
                attempts.add(describeAttempt(template, category));
            }
        }
        if (log.isDebugEnabled()) {
            log.debug("Mission slot empty user={} pool={} forcedBand={} reason=all-templates-exhausted attempts={}",
                    draw.ctx().userId(), draw.pool(), draw.forcedBand(), attempts);
        }
        return null;
    }

    public UserMission pickAndBuildForCategory(MissionDraw draw, List<MissionTemplate> pool, Category category,
            Set<UUID> excludeTemplateIds) {
        MissionBand forcedBand = draw.forcedBand();
        if (pool.isEmpty()) {
            log.warn("Mission template pool empty pool={} category={} forcedBand={}",
                    draw.pool(), category.getCode(), forcedBand);
            return null;
        }
        List<MissionTemplate> shuffled = pool.stream()
                .filter(t -> excludeTemplateIds == null || !excludeTemplateIds.contains(t.getId()))
                .collect(Collectors.toCollection(ArrayList::new));
        if (shuffled.isEmpty())
            shuffled = new ArrayList<>(pool);
        Collections.shuffle(shuffled, draw.rng());
        List<String> tried = log.isDebugEnabled() ? new ArrayList<>() : null;
        for (MissionTemplate template : shuffled) {
            LAST_FAIL_REASON.remove();
            UserMission built = buildMission(draw, template, category);
            if (built != null)
                return built;
            if (tried != null) {
                tried.add(describeAttempt(template, null));
            }
        }
        if (log.isDebugEnabled()) {
            log.debug(
                    "Mission slot empty user={} pool={} category={} forcedBand={} reason=all-templates-exhausted attempts={}",
                    draw.ctx().userId(), draw.pool(), category.getCode(), forcedBand, tried);
        }
        return null;
    }

    private UserMission buildMission(MissionDraw draw, MissionTemplate template, Category category) {
        if (category == null && !typeAllowsNullCategory(template.getType()))
            return failBuild("no-category-for-type");
        MissionBand band = draw.forcedBand() != null ? draw.forcedBand() : pickBand(draw.rng());
        MissionRequest request = new MissionRequest(draw, template, category, band,
                skillService.skillLevelFor(draw.ctx(), category));
        MissionTarget target = targets.targetFor(request);
        return target == null ? null : build(request, target);
    }

    private UserMission build(MissionRequest request, MissionTarget target) {
        MissionDraw draw = request.draw();
        MissionTemplate template = request.template();
        int xp = calibrationService.computeXpReward(template, request.skillLevel(), target.band(),
                target.snipeDistance());
        int minXp = template.getType() == MissionType.XP_IN_WINDOW ? MIN_XP_WINDOW_REWARD : 0;
        return target.aim().apply(UserMission.builder())
                .user(userRepository.getReferenceById(request.userId()))
                .template(template)
                .pool(draw.pool())
                .category(request.category())
                .band(target.band())
                .assignedSkillLevel(request.skillLevel())
                .assignedSkillThreshold(skillService.skillThresholdFor(draw.ctx(), request.category()))
                .expiresAt(draw.expiresAt())
                .xpReward(Math.max(minXp, (int) Math.round(xp * target.xpBoost())))
                .itemReward(rollItemReward(template, draw))
                .build();
    }

    private Category pickCategoryForType(MissionAssignmentContext ctx, MissionTemplate template, Random rng,
            Set<UUID> exclude) {
        if (UNCATEGORISED.contains(template.getType()))
            return null;
        if (template.getType() == MissionType.PLAY_N_MAPS && template.getCode() != null
                && template.getCode().endsWith("_any"))
            return null;
        List<Category> filtered = ctx.activeCategories().stream()
                .filter(c -> !exclude.contains(c.getId()))
                .toList();
        if (filtered.isEmpty())
            filtered = ctx.activeCategories();
        return filtered.get(rng.nextInt(filtered.size()));
    }

    private boolean typeAllowsNullCategory(MissionType type) {
        return type == MissionType.PLAY_N_MAPS || UNCATEGORISED.contains(type);
    }

    public MissionTemplate weightedPickExcluding(List<MissionTemplate> pool, Random rng, Set<UUID> exclude) {
        int total = 0;
        for (MissionTemplate t : pool) {
            if (!exclude.contains(t.getId()))
                total += t.getWeight();
        }
        if (total <= 0)
            return null;
        int roll = rng.nextInt(total);
        int acc = 0;
        for (MissionTemplate t : pool) {
            if (exclude.contains(t.getId()))
                continue;
            acc += t.getWeight();
            if (roll < acc)
                return t;
        }
        return null;
    }

    private MissionBand pickBand(Random rng) {
        int roll = rng.nextInt(100);
        if (roll < 30)
            return MissionBand.easy;
        if (roll < 70)
            return MissionBand.medium;
        if (roll < 95)
            return MissionBand.hard;
        return MissionBand.extreme;
    }

    public Item rollCrateDrop(MissionTemplate template, Random rng, Item crate) {
        if (template.getAwardsItem() != null)
            return template.getAwardsItem();
        return crate != null && rng.nextInt(100) < 20 ? crate : null;
    }

    private Item rollItemReward(MissionTemplate template, MissionDraw draw) {
        Random rng = draw.rng();
        MissionPoolCache cache = draw.cache();
        Item item = rollCrateDrop(template, rng, cache.eventCrate());
        if (item != null)
            return item;
        List<Item> pool = cache.poolableItems();
        if (pool.isEmpty())
            return null;
        if (rng.nextInt(100) >= 15)
            return null;
        return pool.get(rng.nextInt(pool.size()));
    }

    private String describeAttempt(MissionTemplate template, Category category) {
        String reason = LAST_FAIL_REASON.get();
        String suffix = category != null ? "/" + category.getCode() : "/-";
        return template.getCode() + suffix + ":" + (reason != null ? reason : "no-reason");
    }

    static <T> T failBuild(String reason) {
        LAST_FAIL_REASON.set(reason);
        return null;
    }
}
