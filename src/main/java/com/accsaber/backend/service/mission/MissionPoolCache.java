package com.accsaber.backend.service.mission;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.mission.MissionTemplate;

public record MissionPoolCache(
        List<MissionTemplate> daily,
        List<MissionTemplate> weekly,
        List<Item> poolableItems,
        Item eventCrate,
        ConcurrentHashMap<UUID, Double> mapWrApByDifficulty,
        ConcurrentHashMap<UUID, UUID> mostPlayedMapByCategory,
        ConcurrentHashMap<UUID, UUID> leastPlayedMapByCategory) {

    public MissionPoolCache(List<MissionTemplate> daily, List<MissionTemplate> weekly, List<Item> poolableItems,
            Item eventCrate) {
        this(daily, weekly, poolableItems, eventCrate, new ConcurrentHashMap<>(), new ConcurrentHashMap<>(),
                new ConcurrentHashMap<>());
    }

    public static MissionPoolCache empty() {
        return new MissionPoolCache(List.of(), List.of(), List.of(), null);
    }
}
