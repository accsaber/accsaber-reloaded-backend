package com.accsaber.backend.model.dto.request.application;

import java.util.UUID;

import org.springframework.web.bind.annotation.BindParam;

import jakarta.validation.constraints.NotBlank;

public record TokenRequest(
        @BindParam("grant_type") @NotBlank String grantType,
        String code,
        @BindParam("redirect_uri") String redirectUri,
        @BindParam("client_id") UUID clientId,
        @BindParam("client_secret") String clientSecret,
        @BindParam("code_verifier") String codeVerifier,
        @BindParam("refresh_token") String refreshToken) {
}
