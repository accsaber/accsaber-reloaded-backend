package com.accsaber.backend.controller.chat;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.model.dto.request.OnCreate;
import com.accsaber.backend.model.dto.request.chat.BridgedMessageRequest;
import com.accsaber.backend.model.dto.request.chat.ChatRelayRequest;
import com.accsaber.backend.model.dto.response.chat.ChatMessageResponse;
import com.accsaber.backend.model.dto.response.chat.ChatRelayResponse;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.security.RequiresScope;
import com.accsaber.backend.service.chat.ChatRelayService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/chat-relays")
@RequiredArgsConstructor
@Tag(name = "Chat relays")
public class ChatRelayController {

    private final ChatRelayService relayService;

    @Operation(summary = "Relay a chat to a channel", description = "discordId is whoever asked for it. They need "
            + "a linked account that can relay that chat: commander or founder for a clan, the owner for a campaign.")
    @PreAuthorize("hasRole('APPLICATION')")
    @RequiresScope(ApplicationScope.CHATS_RELAY)
    @PostMapping
    public ResponseEntity<ChatRelayResponse> create(
            @Valid @RequestBody ChatRelayRequest request,
            @AuthenticationPrincipal UUID applicationId) {
        return ResponseEntity.status(HttpStatus.CREATED).body(relayService.create(applicationId, request));
    }

    @Operation(summary = "Relays of a chat", description = "A player gives clanId or campaignId and has to be in "
            + "that chat. An application gets its own relays.")
    @PreAuthorize("isAuthenticated()")
    @RequiresScope(ApplicationScope.CHATS_RELAY)
    @GetMapping
    public ResponseEntity<List<ChatRelayResponse>> list(
            @RequestParam(required = false) UUID clanId,
            @RequestParam(required = false) UUID campaignId,
            @AuthenticationPrincipal Object principal) {
        return ResponseEntity.ok(relayService.list(principal, clanId, campaignId));
    }

    @Operation(summary = "Stop a relay", description = "The application that owns it, or a player who can relay "
            + "that chat.")
    @PreAuthorize("isAuthenticated()")
    @RequiresScope(ApplicationScope.CHATS_RELAY)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id, @AuthenticationPrincipal Object principal) {
        relayService.delete(principal, id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Post a relayed message", description = "A linked account that is in the chat posts as "
            + "its player. Anyone else posts under the given name and avatar.")
    @PreAuthorize("hasRole('APPLICATION')")
    @RequiresScope(ApplicationScope.CHATS_RELAY)
    @PostMapping("/{id}/messages")
    public ResponseEntity<ChatMessageResponse> post(
            @PathVariable UUID id,
            @Validated(OnCreate.class) @RequestBody BridgedMessageRequest request,
            @AuthenticationPrincipal UUID applicationId) {
        return ResponseEntity.status(HttpStatus.CREATED).body(relayService.post(applicationId, id, request));
    }

    @Operation(summary = "Edit a message it relayed", description = "Only the content changes.")
    @PreAuthorize("hasRole('APPLICATION')")
    @RequiresScope(ApplicationScope.CHATS_RELAY)
    @PatchMapping("/{id}/messages/{messageId}")
    public ResponseEntity<ChatMessageResponse> edit(
            @PathVariable UUID id,
            @PathVariable UUID messageId,
            @Valid @RequestBody BridgedMessageRequest request,
            @AuthenticationPrincipal UUID applicationId) {
        return ResponseEntity.ok(relayService.edit(applicationId, id, messageId, request.content()));
    }
}
