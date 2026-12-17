package com.accsaber.backend.controller.user;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.model.dto.request.UserRelationRequest;
import com.accsaber.backend.model.dto.response.player.UserRelationCounts;
import com.accsaber.backend.model.dto.response.player.UserRelationResponse;
import com.accsaber.backend.model.dto.response.score.ScoreResponse;
import com.accsaber.backend.model.entity.user.UserRelationType;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.security.RequiresScope;
import com.accsaber.backend.service.infra.CategoryService;
import com.accsaber.backend.service.player.UserRelationService;
import com.accsaber.backend.service.score.ScoreQueryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/users")
@RequiredArgsConstructor
@Tag(name = "Players")
public class UserRelationController {

    private final UserRelationService relationService;
    private final ScoreQueryService scoreQueryService;
    private final CategoryService categoryService;

    @Operation(summary = "Your relations", description = "Only place your blocked list shows up. Pass type to "
            + "filter.")
    @GetMapping("/me/relations")
    public ResponseEntity<Page<UserRelationResponse>> getMyRelations(
            @RequestParam(required = false) UserRelationType type,
            @AuthenticationPrincipal PlayerUserDetails principal,
            @PageableDefault(size = 20) Pageable pageable) {
        Long userId = PlayerUserDetails.require(principal).getUserId();
        return ResponseEntity.ok(relationService.findByUser(userId, type, true, pageable));
    }

    @Operation(summary = "Friends' scores", description = "Best AP first. Blocked type gives "
            + "an error. includePrincipal=true adds your own scores.")
    @GetMapping("/me/relations/scores")
    public ResponseEntity<Page<ScoreResponse>> getRelationScores(
            @RequestParam(required = false) UserRelationType type,
            @RequestParam(required = false) String categoryId,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "false") boolean includePrincipal,
            @AuthenticationPrincipal PlayerUserDetails principal,
            @PageableDefault(size = 20, sort = "ap", direction = Sort.Direction.DESC) Pageable pageable) {
        Long userId = PlayerUserDetails.require(principal).getUserId();
        return ResponseEntity.ok(scoreQueryService.findByUserRelations(userId, type,
                categoryService.resolveId(categoryId), search, includePrincipal, pageable));
    }

    @Operation(summary = "Follow, rival or block", description = "It only goes one way, you won't show up on their "
                + "list.")
    @RequiresScope(ApplicationScope.RELATIONS_WRITE)
    @PostMapping("/me/relations")
    public ResponseEntity<UserRelationResponse> createRelation(
            @Valid @RequestBody UserRelationRequest request,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        Long userId = PlayerUserDetails.require(principal).getUserId();
        UserRelationResponse response = relationService.create(userId, request.getTargetUserId(), request.getType());
        return ResponseEntity.status(201).body(response);
    }

    @Operation(summary = "Remove a relation", description = "Takes the relation ID, not the player's ID.")
    @RequiresScope(ApplicationScope.RELATIONS_WRITE)
    @DeleteMapping("/me/relations/{relationId}")
    public ResponseEntity<Void> deleteRelation(
            @PathVariable UUID relationId,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        Long userId = PlayerUserDetails.require(principal).getUserId();
        relationService.delete(userId, relationId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Relation counts", description = "With a token: blockedCount on your own profile, "
            + "and the following and rival counts their privacy lets you see.")
    @GetMapping("/{userId}/relations/counts")
    public ResponseEntity<UserRelationCounts> getRelationCounts(
            @PathVariable Long userId,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(relationService.countsFor(userId, principal != null ? principal.getUserId() : null));
    }

    @Operation(summary = "Someone else's relations", description = "Outgoing by default, incoming is who "
            + "added them. Blocked never shows. Outgoing obeys their privacy settings. Private followers show up "
            + "in incoming as hidden entries with no details.")
    @GetMapping("/{userId}/relations")
    public ResponseEntity<Page<UserRelationResponse>> getUserRelations(
            @PathVariable Long userId,
            @RequestParam(required = false) UserRelationType type,
            @RequestParam(defaultValue = "outgoing") String direction,
            @AuthenticationPrincipal PlayerUserDetails principal,
            @PageableDefault(size = 20) Pageable pageable) {
        Long viewerId = principal != null ? principal.getUserId() : null;
        if ("incoming".equalsIgnoreCase(direction)) {
            return ResponseEntity.ok(relationService.findByTarget(userId, type, viewerId, pageable));
        }
        return ResponseEntity.ok(relationService.findByUser(userId, type, false, viewerId, pageable));
    }
}
