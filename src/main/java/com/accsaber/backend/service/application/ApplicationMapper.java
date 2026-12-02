package com.accsaber.backend.service.application;

import org.springframework.stereotype.Component;

import com.accsaber.backend.model.dto.response.application.ApplicationResponse;
import com.accsaber.backend.model.dto.response.application.AuthorizedApplicationResponse;
import com.accsaber.backend.model.dto.response.application.AuthorizedPlayerResponse;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.application.ApplicationGrant;
import com.accsaber.backend.service.clan.ClanRefCache;

@Component
public class ApplicationMapper {

    public ApplicationResponse toResponse(Application application) {
        return new ApplicationResponse(
                application.getId(),
                application.getName(),
                application.getDescription(),
                application.getIconUrl(),
                ClanRefCache.playerRef(application.getOwner()),
                application.isConfidential(),
                application.getRedirectUris(),
                application.getScopes(),
                application.isActive(),
                application.getSuspendedAt(),
                application.getSuspensionReason(),
                application.getCreatedAt());
    }

    public AuthorizedPlayerResponse toAuthorizedPlayer(ApplicationGrant grant) {
        return new AuthorizedPlayerResponse(ClanRefCache.playerRef(grant.getUser()), grant.getScopes(),
                grant.getCreatedAt());
    }

    public AuthorizedApplicationResponse toAuthorized(ApplicationGrant grant) {
        return new AuthorizedApplicationResponse(toResponse(grant.getApplication()), grant.getScopes(),
                grant.getCreatedAt());
    }
}
