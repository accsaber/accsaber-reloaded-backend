package com.accsaber.backend.controller.clan;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.model.dto.request.chat.SendChatMessageRequest;
import com.accsaber.backend.model.dto.response.chat.ChatMessageResponse;
import com.accsaber.backend.model.dto.response.chat.ChatUnreadResponse;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.security.RequiresScope;
import com.accsaber.backend.service.chat.ChatPost;
import com.accsaber.backend.service.chat.ChatService;
import com.accsaber.backend.service.clan.ClanChatChannel;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/clans")
@RequiredArgsConstructor
@Tag(name = "Clans")
public class ClanChatController {

    private final ChatService chatService;
    private final ClanChatChannel clanChatChannel;

    @Operation(summary = "Read clan chat",
            description = "Members only, newest first. Messages have content, clan events have an event like "
                    + "member_joined instead. events=false keeps only messages, events=true only clan events, "
                    + "leave it out for both. Live feed at /ws/clans/chat?clanId=...&token=...")
    @PreAuthorize("isAuthenticated()")
    @RequiresScope(ApplicationScope.CLANS_CHAT_READ)
    @GetMapping("/{clanId}/chat")
    public ResponseEntity<Page<ChatMessageResponse>> messages(
            @AuthenticationPrincipal PlayerUserDetails principal,
            @PathVariable UUID clanId,
            @RequestParam(required = false) Boolean events,
            @PageableDefault(size = 50, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(clanChatChannel.messages(clanId, principal, events, pageable));
    }

    @Operation(summary = "Unread clan chat count",
            description = "Members only. Messages after since that you didn't write, capped at 99, plus the newest "
                    + "message time. events filters both the same way as reading the chat. "
                    + "Cheap enough to poll instead of reading the chat.")
    @PreAuthorize("isAuthenticated()")
    @RequiresScope(ApplicationScope.CLANS_CHAT_READ)
    @GetMapping("/{clanId}/chat/unread")
    public ResponseEntity<ChatUnreadResponse> unread(
            @AuthenticationPrincipal PlayerUserDetails principal,
            @PathVariable UUID clanId,
            @RequestParam Instant since,
            @RequestParam(required = false) Boolean events) {
        return ResponseEntity.ok(clanChatChannel.unread(clanId, principal, since, events));
    }

    @Operation(summary = "Post in clan chat", description = "Members only. Chat rate limit applies.")
    @PreAuthorize("isAuthenticated()")
    @RequiresScope(ApplicationScope.CLANS_CHAT_WRITE)
    @PostMapping("/{clanId}/chat")
    public ResponseEntity<ChatMessageResponse> send(
            @AuthenticationPrincipal PlayerUserDetails principal,
            @PathVariable UUID clanId,
            @Valid @RequestBody SendChatMessageRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                chatService.sendMessage(clanChatChannel, clanId, ChatPost.of(principal, request)));
    }
}
