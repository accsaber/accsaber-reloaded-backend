package com.accsaber.backend.security;

import java.util.List;
import java.util.UUID;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

public class ApplicationAuthentication extends AbstractAuthenticationToken {

    private final UUID applicationId;

    public ApplicationAuthentication(UUID applicationId) {
        super(List.of(new SimpleGrantedAuthority("ROLE_APPLICATION")));
        this.applicationId = applicationId;
        setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return null;
    }

    @Override
    public UUID getPrincipal() {
        return applicationId;
    }
}
