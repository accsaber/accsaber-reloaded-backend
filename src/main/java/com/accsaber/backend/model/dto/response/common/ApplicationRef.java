package com.accsaber.backend.model.dto.response.common;

import java.util.UUID;

import com.accsaber.backend.model.entity.application.Application;

public record ApplicationRef(UUID id, String name, String iconUrl) {

    public static ApplicationRef of(Application application) {
        return application == null ? null : new ApplicationRef(application.getId(), application.getName(),
                application.getIconUrl());
    }
}
