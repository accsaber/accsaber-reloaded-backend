package com.accsaber.backend.model.dto.response.webhook;

import java.util.List;

import com.accsaber.backend.model.dto.response.chat.ChatMessageResponse;

public record ChatRelayMessage(List<String> externalIds, ChatMessageResponse message) {
}
