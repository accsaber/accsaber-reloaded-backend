package com.accsaber.backend.model.dto.request.item;

import java.time.Instant;
import java.util.List;

import com.accsaber.backend.model.dto.request.OnCreate;
import com.accsaber.backend.model.dto.request.milestone.MilestoneRewardRequest;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RedeemCodeRequest(
        @NotNull(groups = OnCreate.class)
        @Pattern(regexp = "[A-Za-z0-9_-]{4,32}",
                message = "must be 4 to 32 letters, numbers, dashes or underscores") String code,
        @NotNull(groups = OnCreate.class) @Size(min = 1) List<@Valid @NotNull MilestoneRewardRequest> rewards,
        Instant startsAt,
        @Future Instant endsAt) {
}
