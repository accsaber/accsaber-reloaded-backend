package com.accsaber.backend.model.dto.request.chat;

import java.util.UUID;

import com.accsaber.backend.validation.CleanText;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ChatRelayRequest(
        UUID clanId,
        UUID campaignId,
        @NotBlank @Pattern(regexp = "\\d{5,19}") String discordId,
        @NotBlank @Size(max = 64) String externalId,
        @NotBlank @Size(max = 100) @CleanText String label) {
}
