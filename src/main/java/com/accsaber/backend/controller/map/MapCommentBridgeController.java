package com.accsaber.backend.controller.map;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.model.dto.request.chat.BridgedMessageRequest;
import com.accsaber.backend.model.dto.response.chat.ChatMessageResponse;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.security.RequiresScope;
import com.accsaber.backend.service.map.MapCommentBridgeService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/maps")
@RequiredArgsConstructor
@Tag(name = "Maps")
@PreAuthorize("hasRole('APPLICATION')")
public class MapCommentBridgeController {

    private final MapCommentBridgeService bridgeService;

    @Operation(summary = "Relay a Discord message as a comment", description = "A linked Discord account "
            + "posts as its player. Anyone else posts under the given name and avatar.")
    @RequiresScope(ApplicationScope.MAPS_COMMENTS_BRIDGE)
    @PostMapping("/difficulties/{difficultyId}/comments/bridged")
    public ResponseEntity<ChatMessageResponse> relay(
            @PathVariable UUID difficultyId,
            @Valid @RequestBody BridgedMessageRequest request,
            @AuthenticationPrincipal UUID applicationId) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(bridgeService.post(applicationId, difficultyId, request));
    }
}
