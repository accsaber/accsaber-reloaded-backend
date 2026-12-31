package com.accsaber.backend.controller.item;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.model.dto.request.item.DisintegrateRequest;
import com.accsaber.backend.model.dto.request.item.EquipItemRequest;
import com.accsaber.backend.model.dto.request.item.InventoryFilter;
import com.accsaber.backend.model.dto.request.item.ItemHolderSort;
import com.accsaber.backend.model.dto.request.item.ItemPreviewRequest;
import com.accsaber.backend.model.dto.request.item.RedeemRequest;
import com.accsaber.backend.model.dto.response.item.DisintegrationResponse;
import com.accsaber.backend.model.dto.response.item.EssenceBalanceResponse;
import com.accsaber.backend.model.dto.response.item.ItemModifierResponse;
import com.accsaber.backend.model.dto.response.item.ItemResponse;
import com.accsaber.backend.model.dto.response.item.ItemTypeResponse;
import com.accsaber.backend.model.dto.response.item.UnusualEffectGroupsResponse;
import com.accsaber.backend.model.dto.response.item.UnusualEffectResponse;
import com.accsaber.backend.model.dto.response.item.UserItemResponse;
import com.accsaber.backend.model.dto.response.milestone.MilestoneRewardResponse;
import com.accsaber.backend.model.dto.response.statistics.ItemHolderResponse;
import com.accsaber.backend.model.entity.item.ItemRarity;
import com.accsaber.backend.model.entity.item.ItemSource;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.security.RequiresScope;
import com.accsaber.backend.service.item.ItemDisintegrationService;
import com.accsaber.backend.service.item.ItemEquipService;
import com.accsaber.backend.service.item.ItemFileService;
import com.accsaber.backend.service.item.ItemMapper;
import com.accsaber.backend.service.item.ItemService;
import com.accsaber.backend.service.item.ItemTypeService;
import com.accsaber.backend.service.item.RedeemCodeService;
import com.accsaber.backend.service.item.UnusualEffectService;
import com.accsaber.backend.service.stats.ItemStatisticsService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1")
@RequiredArgsConstructor
@Tag(name = "Items and Market")
public class ItemController {

    private final ItemService itemService;
    private final ItemEquipService itemEquipService;
    private final ItemFileService itemFileService;
    private final ItemDisintegrationService itemDisintegrationService;
    private final ItemTypeService itemTypeService;
    private final UnusualEffectService unusualEffectService;
    private final ItemStatisticsService itemStatisticsService;
    private final RedeemCodeService redeemCodeService;

    @Operation(summary = "Item types", description = "The type decides the equip slot. Pass its key when "
            + "you equip or clear a slot.")
    @GetMapping("/item-types")
    public ResponseEntity<List<ItemTypeResponse>> listTypes() {
        return ResponseEntity.ok(itemTypeService.findPlayerTypes().stream()
                .map(ItemMapper::toTypeResponse)
                .toList());
    }

    @Operation(summary = "Item modifiers", description = "Rolled on crate opens, per item copy. Not the "
            + "same as score modifiers.")
    @GetMapping("/item-modifiers")
    public ResponseEntity<List<ItemModifierResponse>> listModifiers() {
        return ResponseEntity.ok(itemService.findAllActiveModifiers().stream()
                .map(ItemMapper::toModifierResponse)
                .toList());
    }

    @Operation(summary = "Unusual effects", description = "Each one is on a single copy of an item.")
    @GetMapping("/unusual-effects")
    public ResponseEntity<List<UnusualEffectResponse>> listUnusualEffects() {
        return ResponseEntity.ok(unusualEffectService.findAll(false).stream()
                .map(ItemMapper::toUnusualEffectResponse)
                .toList());
    }

    @Operation(summary = "Unusual effects by crate", description = "Effects with no crate are in ungrouped. Hidden "
            + "crate effects are left out.")
    @GetMapping("/unusual-effects/grouped")
    public ResponseEntity<UnusualEffectGroupsResponse> listUnusualEffectsGrouped() {
        return ResponseEntity.ok(unusualEffectService.findAllGrouped(false));
    }

    @Operation(summary = "Item catalogue", description = "Filter with typeId. Clan cosmetics only show when you ask "
            + "for their type. Hidden items don't show.")
    @GetMapping("/items")
    public ResponseEntity<List<ItemResponse>> listItems(@RequestParam(required = false) UUID typeId) {
        var items = typeId == null
                ? itemService.findPlayerCatalogue()
                : itemService.findByType(typeId, false);
        return ResponseEntity.ok(items.stream().map(ItemMapper::toItemResponse).toList());
    }

    @Operation(summary = "Get one item")
    @GetMapping("/items/{id}")
    public ResponseEntity<ItemResponse> getItem(@PathVariable UUID id) {
        return ResponseEntity.ok(ItemMapper.toItemResponse(itemService.findById(id)));
    }

    @Operation(summary = "Who owns an item", description = "One row per player. A modifier filter only matches "
            + "one copy with all of them. Sort is RECENT, RANK or FOLLOWING, which needs you signed in.")
    @GetMapping("/items/{id}/holders")
    public ResponseEntity<Page<ItemHolderResponse>> getItemHolders(
            @PathVariable UUID id,
            @RequestParam(required = false) List<String> modifier,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "RECENT") ItemHolderSort sort,
            @AuthenticationPrincipal PlayerUserDetails principal,
            @PageableDefault(size = 20) Pageable pageable) {
        itemService.findById(id);
        Long viewerId = PlayerUserDetails.idOrNull(principal);
        return ResponseEntity.ok(itemStatisticsService.getItemHolders(id, modifier, search, sort, viewerId, pageable));
    }

    @Operation(summary = "Preview an item combo", description = "Renders an item with a modifier and an "
            + "unusual effect. Nothing is saved.")
    @PostMapping("/items/preview")
    @PreAuthorize("hasAnyRole('ADMIN', 'CREATIVE')")
    public ResponseEntity<UserItemResponse> previewItem(@Valid @RequestBody ItemPreviewRequest request) {
        return ResponseEntity.ok(itemService.previewItem(
                request.getItemId(),
                request.getUnusualEffectId(),
                request.getModifierKeys(),
                request.getVariantKey()));
    }

    @Operation(summary = "A player's collection", description = "Flat list, filter it with typeKey. Use the "
            + "inventory route for paging and filters.")
    @GetMapping("/users/{userId}/items")
    public ResponseEntity<List<UserItemResponse>> getUserItems(
            @PathVariable Long userId,
            @RequestParam(required = false) String typeKey) {
        return ResponseEntity.ok(itemService.findUserCollectionHydrated(userId, typeKey));
    }

    @Operation(summary = "What a player has equipped", description = "A map keyed by type.")
    @GetMapping("/users/{userId}/items/equipped")
    public ResponseEntity<Map<String, UserItemResponse>> getEquipped(@PathVariable Long userId) {
        return ResponseEntity.ok(itemService.findEquippedHydrated(userId));
    }

    @Operation(summary = "A player's inventory", description = "Paged, with filters for type, rarity, modifier, "
            + "tradeable, source, deprecated and equipped. Most filters take several values. Sorting by crate "
            + "puts non crate items last. includeUnowned adds every visible item they lack, with no linkId and quantity 0. duplicates "
            + "counts copies among the rows the other filters keep.")
    @GetMapping("/users/{userId}/inventory")
    public ResponseEntity<Page<UserItemResponse>> getInventory(
            @PathVariable Long userId,
            @RequestParam(required = false) List<String> typeKey,
            @RequestParam(required = false) List<ItemRarity> rarity,
            @RequestParam(required = false) List<String> modifierKey,
            @RequestParam(required = false) Boolean tradeable,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) List<ItemSource> source,
            @RequestParam(required = false) List<UUID> crateItemId,
            @RequestParam(required = false) Boolean deprecated,
            @RequestParam(required = false) Boolean duplicates,
            @RequestParam(required = false) Boolean equipped,
            @RequestParam(defaultValue = "false") boolean includeUnowned,
            @PageableDefault(size = 50, sort = "awardedAt", direction = Sort.Direction.DESC) Pageable pageable) {
        InventoryFilter filter = new InventoryFilter(typeKey, rarity, modifierKey, tradeable, search, source,
                crateItemId, deprecated, duplicates, equipped, includeUnowned);
        return ResponseEntity.ok(itemService.findInventoryHydrated(userId, filter, pageable));
    }

    @Operation(summary = "Crates a player's items came from", description = "Only crates they still own "
            + "something from, sorted by name.")
    @GetMapping("/users/{userId}/inventory/crates")
    public ResponseEntity<List<ItemResponse>> getInventoryCrates(@PathVariable Long userId) {
        return ResponseEntity.ok(itemService.findInventoryCrates(userId));
    }

    @Operation(summary = "Equip an item", description = "The item type picks the slot. Whatever was there comes off "
            + "on its own.")
    @RequiresScope(ApplicationScope.PROFILE_WRITE)
    @PostMapping("/users/me/items/equip")
    public ResponseEntity<Void> equip(
            @Valid @RequestBody EquipItemRequest request,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        itemEquipService.equip(PlayerUserDetails.require(principal).getUserId(), request.linkId(), request.variantKey());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Clear a slot", description = "Pass the type key. The item stays in your inventory.")
    @RequiresScope(ApplicationScope.PROFILE_WRITE)
    @DeleteMapping("/users/me/items/equip/{typeKey}")
    public ResponseEntity<Void> unequip(
            @PathVariable String typeKey,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        itemEquipService.unequip(PlayerUserDetails.require(principal).getUserId(), typeKey);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Download an item's file", description = "You need to own the item. The copy is signed to "
            + "you and won't work for anyone else.")
    @GetMapping("/users/me/items/{linkId}/download")
    public ResponseEntity<byte[]> downloadItemFile(
            @PathVariable UUID linkId,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        var file = itemFileService.download(PlayerUserDetails.require(principal).getUserId(), linkId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.fileName() + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(file.bytes());
    }

    @Operation(summary = "Disintegrate items", description = "Turns items into essence. All or nothing. "
            + "This cannot be undone. Confirm with the player first.")
    @PostMapping("/users/me/items/disintegrate")
    public ResponseEntity<DisintegrationResponse> disintegrate(
            @Valid @RequestBody DisintegrateRequest request,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        Long me = PlayerUserDetails.require(principal).getUserId();
        return ResponseEntity.ok(itemDisintegrationService.disintegrate(me, request.getEntries()));
    }

    @Operation(summary = "Redeem a code", description = "Self-explanatory, returns what you obtained.")
    @PostMapping("/users/me/items/redeem")
    public ResponseEntity<List<MilestoneRewardResponse>> redeemCode(
            @Valid @RequestBody RedeemRequest request,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        Long me = PlayerUserDetails.require(principal).getUserId();
        return ResponseEntity.ok(redeemCodeService.redeem(me, request.code()));
    }

    @Operation(summary = "A player's essence", description = "You get essence from disintegrating items and "
            + "spend it on the market. reserved only shows on your own.")
    @GetMapping("/users/{userId}/essence")
    public ResponseEntity<EssenceBalanceResponse> getEssenceBalance(
            @PathVariable Long userId,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(itemDisintegrationService.getEssence(userId, PlayerUserDetails.idOrNull(principal)));
    }
}
