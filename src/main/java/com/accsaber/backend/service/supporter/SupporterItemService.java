package com.accsaber.backend.service.supporter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.item.ItemSource;
import com.accsaber.backend.model.entity.supporter.SupporterAccount;
import com.accsaber.backend.model.entity.supporter.SupporterTier;
import com.accsaber.backend.repository.item.ItemRepository;
import com.accsaber.backend.repository.item.UserItemLinkRepository;
import com.accsaber.backend.repository.supporter.SupporterAccountRepository;
import com.accsaber.backend.service.item.ItemAwardService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class SupporterItemService {

    private static final List<TierItem> TIER_ITEMS = List.of(
            new TierItem(0, "profile_border_shape", "Extra Life"),
            new TierItem(1, "profile_border_color", "Bronze Afterglow"),
            new TierItem(1, "title", "1UP"),
            new TierItem(1, "profile_thumbnail_background", "Coin Slot"),
            new TierItem(2, "profile_border_color", "Silver Scanline"),
            new TierItem(2, "title", "2UP"),
            new TierItem(2, "profile_thumbnail_background", "Bonus Stage"),
            new TierItem(3, "profile_border_color", "Golden Jackpot"),
            new TierItem(3, "title", "3UP"),
            new TierItem(3, "profile_thumbnail_background", "Attract Mode"));

    private final SupporterAccountRepository supporterAccountRepository;
    private final ItemRepository itemRepository;
    private final UserItemLinkRepository userItemLinkRepository;
    private final ItemAwardService itemAwardService;

    public void grant(Long userId, SupporterTier tier) {
        for (Unlock unlock : unlocks()) {
            if (unlock.sortOrder() <= tier.getSortOrder())
                award(userId, unlock.item(), tier);
        }
    }

    @Transactional
    public CompletableFuture<Void> grantMissing() {
        List<SupporterAccount> active = supporterAccountRepository.findActive();
        List<Unlock> unlocks = unlocks();
        if (!active.isEmpty() && !unlocks.isEmpty())
            grantMissing(active, unlocks);
        return CompletableFuture.completedFuture(null);
    }

    private void grantMissing(List<SupporterAccount> active, List<Unlock> unlocks) {
        Map<Long, Set<UUID>> owned = userItemLinkRepository.findOwnedPairs(
                active.stream().map(SupporterAccount::getUserId).toList(),
                unlocks.stream().map(unlock -> unlock.item().getId()).toList()).stream()
                .collect(Collectors.groupingBy(row -> (Long) row[0],
                        Collectors.mapping(row -> (UUID) row[1], Collectors.toSet())));
        for (SupporterAccount account : active) {
            SupporterTier tier = account.getCurrentTier();
            Set<UUID> has = owned.getOrDefault(account.getUserId(), Set.of());
            for (Unlock unlock : unlocks) {
                if (unlock.sortOrder() <= tier.getSortOrder() && !has.contains(unlock.item().getId()))
                    award(account.getUserId(), unlock.item(), tier);
            }
        }
    }

    private void award(Long userId, Item item, SupporterTier tier) {
        itemAwardService.awardSystem(userId, item.getId(), ItemSource.supporter_tier, tier.getTierKey(),
                "Supported the platform through Ko-fi.");
    }

    private List<Unlock> unlocks() {
        List<Item> items = itemRepository.findActiveByNames(TIER_ITEMS.stream().map(TierItem::name).toList());
        List<Unlock> unlocks = new ArrayList<>();
        for (TierItem ref : TIER_ITEMS) {
            Optional<Item> item = items.stream().filter(ref::matches).findFirst();
            if (item.isEmpty()) {
                log.warn("Supporter item missing: {} / {}", ref.typeKey(), ref.name());
                continue;
            }
            unlocks.add(new Unlock(ref.sortOrder(), item.get()));
        }
        return unlocks;
    }

    private record TierItem(int sortOrder, String typeKey, String name) {

        boolean matches(Item item) {
            return name.equals(item.getName()) && typeKey.equals(item.getType().getKey());
        }
    }

    private record Unlock(int sortOrder, Item item) {
    }
}
