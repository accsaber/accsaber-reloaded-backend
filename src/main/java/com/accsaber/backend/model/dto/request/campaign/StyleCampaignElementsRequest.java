package com.accsaber.backend.model.dto.request.campaign;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record StyleCampaignElementsRequest(
        @Size(max = 500) List<@NotNull UUID> ids,
        @Size(max = 500) @Valid List<Connection> connections,
        @NotNull @Valid Style style) {

    public record Connection(@NotNull UUID fromId, @NotNull UUID toId) {
    }

    public record Style(
            @Pattern(regexp = "^$|^#?[A-Za-z0-9]{1,32}$", message = "must be a hex or named color") String borderColor,
            @Pattern(regexp = "^$|^[A-Za-z0-9 _-]{1,32}$", message = "invalid style token") String borderShape,
            @PositiveOrZero Integer size,
            @Pattern(regexp = "^$|^#?[A-Za-z0-9]{1,32}$", message = "must be a hex or named color") String connectionColor) {
    }
}
