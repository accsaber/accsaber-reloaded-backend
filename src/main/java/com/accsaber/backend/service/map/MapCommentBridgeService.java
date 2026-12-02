package com.accsaber.backend.service.map;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.model.dto.request.chat.BridgedMessageRequest;
import com.accsaber.backend.model.dto.response.chat.ChatMessageResponse;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.service.chat.ChatBridge;
import com.accsaber.backend.service.chat.ChatService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class MapCommentBridgeService {

    private final MapDifficultyRepository mapDifficultyRepository;
    private final ChatBridge chatBridge;
    private final ChatService chatService;
    private final MapChatChannel mapChatChannel;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ChatMessageResponse post(UUID applicationId, UUID difficultyId, BridgedMessageRequest request) {
        mapDifficultyRepository.requireCommentable(difficultyId);
        return chatService.relay(mapChatChannel, difficultyId,
                chatBridge.toPost(applicationId, request, playerId -> true));
    }
}
