package com.accsaber.backend.model.dto.request.application;

import java.util.List;

import com.accsaber.backend.model.dto.request.OnCreate;
import com.accsaber.backend.validation.CleanText;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ApplicationRequest(
        @NotBlank(groups = OnCreate.class) @Size(max = 64) @CleanText String name,
        @Size(max = 500) @CleanText String description,
        @Size(max = 10) List<@NotBlank @Size(max = 500) String> redirectUris,
        Boolean confidential) {
}
