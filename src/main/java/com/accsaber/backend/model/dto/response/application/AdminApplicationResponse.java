package com.accsaber.backend.model.dto.response.application;

public record AdminApplicationResponse(ApplicationResponse application, long authorizedPlayers, long webhooks) {
}
