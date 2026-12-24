package com.accsaber.backend.model.dto.request.item;

import jakarta.validation.constraints.NotBlank;

public record RedeemRequest(@NotBlank String code) {
}
