package com.accsaber.backend.model.dto.request.user;

import jakarta.validation.constraints.Pattern;
import io.swagger.v3.oas.annotations.media.Schema;

public record CountryOverrideRequest(
        @Schema(description = "Two letter country code like ES to pin, or null to unpin.", nullable = true)
        @Pattern(regexp = "^[A-Z]{2}$", message = "Country must be a 2-letter ISO 3166-1 alpha-2 code (e.g. DE, US)")
        String country) {
}
