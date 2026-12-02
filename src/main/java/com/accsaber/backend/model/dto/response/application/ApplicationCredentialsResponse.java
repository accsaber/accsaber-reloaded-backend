package com.accsaber.backend.model.dto.response.application;

public record ApplicationCredentialsResponse(ApplicationResponse application, String secret) {
}
