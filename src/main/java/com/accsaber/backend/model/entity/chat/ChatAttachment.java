package com.accsaber.backend.model.entity.chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record ChatAttachment(
        @NotBlank @Size(max = 1000) String url,
        @Size(max = 255) String name,
        @Positive Integer width,
        @Positive Integer height) {
}
