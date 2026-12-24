package com.accsaber.backend.service.item;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.milestone.MilestoneRewardRequest;
import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.repository.item.ItemRepository;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class RewardItems {

    private final ItemRepository itemRepository;

    public Map<UUID, Item> load(List<MilestoneRewardRequest> rewards) {
        List<UUID> ids = rewards.stream().map(MilestoneRewardRequest::getItemId).toList();
        if (ids.size() != ids.stream().distinct().count()) {
            throw new ValidationException("A reward item can only be listed once");
        }
        Map<UUID, Item> items = itemRepository.findAllById(ids).stream()
                .filter(Item::isActive)
                .collect(Collectors.toMap(Item::getId, Function.identity()));
        Instant now = Instant.now();
        for (UUID id : ids) {
            Item item = items.get(id);
            if (item == null) {
                throw new ResourceNotFoundException("Item", id);
            }
            if (!item.isObtainableAt(now)) {
                throw new ValidationException("'" + item.getName() + "' can no longer be handed out as a reward");
            }
        }
        return items;
    }
}
