package com.accsaber.backend.model.dto.request.chat;

import java.util.List;

import com.accsaber.backend.validation.CleanText;

import com.accsaber.backend.model.entity.chat.ChatAttachment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.accsaber.backend.model.dto.request.OnCreate;

public record BridgedMessageRequest(
        @NotBlank(groups = OnCreate.class) @Pattern(regexp = "\\d{5,19}") String discordId,
        @NotBlank(groups = OnCreate.class) @Size(max = 32) @CleanText String senderName,
        @Size(max = 512) String senderAvatarUrl,
        @Size(max = 2000) @CleanText String content,
        @Size(max = 10) List<@Valid ChatAttachment> attachments) {
}
