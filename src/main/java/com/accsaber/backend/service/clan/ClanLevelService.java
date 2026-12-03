package com.accsaber.backend.service.clan;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.IntPredicate;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.config.ClanProperties;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.response.clan.ClanLevelResponse;
import com.accsaber.backend.model.dto.response.clan.ClanLevelStepResponse;
import com.accsaber.backend.model.dto.response.clan.ClanUnlocksResponse;
import com.accsaber.backend.model.dto.response.clan.ClanXpGrantResponse;
import com.accsaber.backend.model.dto.response.milestone.LevelResponse;
import com.accsaber.backend.model.entity.clan.Clan;
import com.accsaber.backend.model.entity.clan.ClanCapacity;
import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.clan.ClanLevelCapacity;
import com.accsaber.backend.model.entity.clan.ClanLevelItem;
import com.accsaber.backend.model.entity.clan.ClanLevelWarMode;
import com.accsaber.backend.model.entity.clan.ClanWarModeAxis;
import com.accsaber.backend.model.entity.clan.ClanXpSource;
import com.accsaber.backend.model.entity.clan.war.ClanArena;
import com.accsaber.backend.model.entity.clan.war.ClanRuleset;
import com.accsaber.backend.model.event.ClanLeveledUpEvent;
import com.accsaber.backend.repository.clan.ClanItemRepository;
import com.accsaber.backend.repository.item.ItemRepository;
import com.accsaber.backend.repository.clan.ClanLevelCapacityRepository;
import com.accsaber.backend.repository.clan.ClanLevelItemRepository;
import com.accsaber.backend.repository.clan.ClanLevelWarModeRepository;
import com.accsaber.backend.repository.clan.ClanMemberRepository;
import com.accsaber.backend.repository.clan.ClanRepository;
import com.accsaber.backend.repository.clan.ClanSeasonRepository;
import com.accsaber.backend.repository.clan.ClanXpGrantRepository;
import com.accsaber.backend.service.item.ItemMapper;
import com.accsaber.backend.service.milestone.LevelService;
import com.accsaber.backend.util.LevelCurve;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ClanLevelService {

    private final LevelService playerLevelService;
    private final ClanRepository clanRepository;
    private final ClanMemberRepository memberRepository;
    private final ClanXpGrantRepository grantRepository;
    private final ClanItemRepository clanItemRepository;
    private final ClanLevelCapacityRepository capacityRepository;
    private final ClanLevelWarModeRepository warModeRepository;
    private final ClanLevelItemRepository levelItemRepository;
    private final ItemRepository itemRepository;
    private final ClanProperties clanProperties;
    private final ClanSeasonRepository seasonRepository;
    private final ApplicationEventPublisher eventPublisher;

    public record CapacityTable(List<ClanLevelCapacity> rows, int maxMembers) {

        public int at(int level, ClanCapacity capacity) {
            int total = rows.stream()
                    .filter(row -> row.getCapacity() == capacity && row.getLevel() <= level)
                    .mapToInt(ClanLevelCapacity::getAmount)
                    .sum();
            return capacity == ClanCapacity.member_slots ? Math.min(total, maxMembers) : total;
        }
    }

    public LevelResponse levelOf(Clan clan) {
        return LevelResponse.of(curve().progressAt(clan.getTotalXp()), clan.getTotalXp(), null);
    }

    public CapacityTable capacities() {
        return new CapacityTable(capacityRepository.findAll(), clanProperties.getMaxMembers());
    }

    public int capacityOf(Clan clan, ClanCapacity capacity) {
        return capacities().at(levelOf(clan).getLevel(), capacity);
    }

    @Transactional
    public List<ClanLevelStepResponse> setCapacity(int level, ClanCapacity capacity, int amount) {
        capacityRepository.save(ClanLevelCapacity.builder().level(level).capacity(capacity).amount(amount).build());
        return table();
    }

    @Transactional
    public List<ClanLevelStepResponse> removeCapacity(int level, ClanCapacity capacity) {
        capacityRepository.deleteById(new ClanLevelCapacity.Key(level, capacity));
        return table();
    }

    @Transactional
    public List<ClanLevelStepResponse> setWarMode(ClanWarModeAxis axis, String mode, int level) {
        warModeRepository.save(ClanLevelWarMode.builder().axis(axis).mode(validMode(axis, mode)).level(level).build());
        return table();
    }

    @Transactional
    public List<ClanLevelStepResponse> removeWarMode(ClanWarModeAxis axis, String mode) {
        warModeRepository.deleteById(new ClanLevelWarMode.Key(axis, validMode(axis, mode)));
        return table();
    }

    @Transactional
    public List<ClanLevelStepResponse> setLevelItem(int level, UUID itemId) {
        Item item = itemRepository.findById(itemId).orElseThrow(() -> new ResourceNotFoundException("Item", itemId));
        if (!item.getType().isClanCosmetic()) {
            throw new ValidationException("itemId", "must be a clan cosmetic");
        }
        ClanLevelItem row = levelItemRepository.findById(itemId)
                .orElseGet(() -> ClanLevelItem.builder().item(item).build());
        row.setLevel(level);
        levelItemRepository.saveAndFlush(row);
        clanItemRepository.grantToClansAtLevel(itemId, level, curve().cumulativeXpForLevel(level));
        return table();
    }

    @Transactional
    public List<ClanLevelStepResponse> removeLevelItem(UUID itemId) {
        levelItemRepository.deleteById(itemId);
        return table();
    }

    private static String validMode(ClanWarModeAxis axis, String mode) {
        try {
            return (axis == ClanWarModeAxis.arena ? ClanArena.valueOf(mode) : ClanRuleset.valueOf(mode)).name();
        } catch (IllegalArgumentException e) {
            throw new ValidationException("mode", "is not a " + axis + " mode");
        }
    }

    public boolean hasWarMode(Clan clan, ClanWarModeAxis axis, String mode) {
        return warModeRepository.findById(new ClanLevelWarMode.Key(axis, mode))
                .map(row -> row.getLevel() <= levelOf(clan).getLevel())
                .orElse(false);
    }

    public double rosterFactor(Clan clan, long openMembers) {
        double strengthShare = clan.getRosterStrength() / clanProperties.getRosterReferenceStrength();
        double memberShare = openMembers / clanProperties.getRosterReferenceMembers();
        return Math.max(1.0, Math.pow(strengthShare * memberShare, clanProperties.getRosterFactorExponent()));
    }

    @Transactional
    public boolean grantXp(UUID clanId, ClanXpAward award) {
        Clan clan = clanRepository.findByIdAndActiveTrue(clanId).orElse(null);
        if (clan == null) {
            return false;
        }
        double factor = award.rosterScaled()
                ? rosterFactor(clan, memberRepository.countByClan_IdAndLeftAtIsNull(clanId))
                : 1.0;
        double amount = award.rawAmount() / factor;
        if (grantRepository.insertIfAbsent(clanId, award.source().name(), award.sourceId(), award.rawAmount(),
                factor, amount) == 0) {
            return false;
        }
        double totalXp = clanRepository.addTotalXp(clanId, amount);
        LevelCurve curve = curve();
        int fromLevel = curve.progressAt(totalXp - amount).level();
        int toLevel = curve.progressAt(totalXp).level();
        if (toLevel > fromLevel) {
            clanItemRepository.grantLevelItems(clanId, fromLevel, toLevel);
            eventPublisher.publishEvent(new ClanLeveledUpEvent(clan, toLevel,
                    loadUnlockRows().unlocks(level -> level > fromLevel && level <= toLevel)));
        }
        return true;
    }

    @Transactional
    public void grantStartingItems(UUID clanId) {
        clanItemRepository.grantLevelItems(clanId, -1, 0);
    }

    public ClanLevelResponse level(UUID clanId) {
        Clan clan = clanRepository.requireActive(clanId);
        LevelResponse progress = levelOf(clan);
        return new ClanLevelResponse(progress, loadUnlockRows().unlocks(level -> level <= progress.getLevel()),
                rosterFactor(clan, memberRepository.countByClan_IdAndLeftAtIsNull(clanId)), seasonXpBySource(clanId));
    }

    private Map<ClanXpSource, Double> seasonXpBySource(UUID clanId) {
        Instant now = Instant.now();
        Map<ClanXpSource, Double> bySource = new EnumMap<>(ClanXpSource.class);
        seasonRepository.findCurrent(now).ifPresent(season -> grantRepository
                .sumBySource(clanId, season.getStartsAt(), now)
                .forEach(row -> bySource.put(ClanXpSource.valueOf(row.getSource()), row.getXp())));
        return bySource;
    }

    public List<ClanLevelStepResponse> table() {
        UnlockRows rows = loadUnlockRows();
        TreeSet<Integer> levels = new TreeSet<>();
        rows.capacities().forEach(row -> levels.add(row.getLevel()));
        rows.warModes().forEach(row -> levels.add(row.getLevel()));
        rows.items().forEach(row -> levels.add(row.getLevel()));
        LevelCurve curve = curve();
        return levels.stream()
                .map(level -> new ClanLevelStepResponse(level, curve.cumulativeXpForLevel(level),
                        rows.unlocks(candidate -> candidate == level)))
                .toList();
    }

    public Page<ClanXpGrantResponse> xpHistory(UUID clanId, Pageable pageable) {
        return grantRepository.findHistory(clanId, PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()))
                .map(ClanMapper::toXpGrantResponse);
    }

    private UnlockRows loadUnlockRows() {
        return new UnlockRows(capacityRepository.findAll(), warModeRepository.findAll(),
                levelItemRepository.findAllWithItems(), clanProperties.getMaxMembers());
    }

    private record UnlockRows(List<ClanLevelCapacity> capacities, List<ClanLevelWarMode> warModes,
            List<ClanLevelItem> items, int maxMembers) {

        ClanUnlocksResponse unlocks(IntPredicate levelFilter) {
            Map<ClanCapacity, Integer> totals = new EnumMap<>(ClanCapacity.class);
            capacities.stream().filter(row -> levelFilter.test(row.getLevel()))
                    .forEach(row -> totals.merge(row.getCapacity(), row.getAmount(), Integer::sum));
            totals.computeIfPresent(ClanCapacity.member_slots, (capacity, amount) -> Math.min(amount, maxMembers));
            List<ClanArena> arenas = warModes.stream()
                    .filter(row -> row.getAxis() == ClanWarModeAxis.arena && levelFilter.test(row.getLevel()))
                    .map(row -> ClanArena.valueOf(row.getMode())).toList();
            List<ClanRuleset> rulesets = warModes.stream()
                    .filter(row -> row.getAxis() == ClanWarModeAxis.ruleset && levelFilter.test(row.getLevel()))
                    .map(row -> ClanRuleset.valueOf(row.getMode())).toList();
            return new ClanUnlocksResponse(totals, arenas, rulesets, items.stream()
                    .filter(row -> levelFilter.test(row.getLevel()))
                    .map(row -> ItemMapper.toItemResponse(row.getItem())).toList());
        }
    }

    private LevelCurve curve() {
        return playerLevelService.getLevelCurve();
    }
}
