package com.accsaber.backend.model.dto.response.webhook;

import com.accsaber.backend.model.dto.response.chat.ChatMessageResponse;
import com.accsaber.backend.model.dto.response.common.MapDifficultyRef;

public record MapCommentResponse(MapDifficultyRef map, ChatMessageResponse comment) {
}
