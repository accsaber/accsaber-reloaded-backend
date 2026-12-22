package com.accsaber.backend.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import com.accsaber.backend.exception.ForbiddenException;
import com.accsaber.backend.exception.UnauthorizedException;
import com.accsaber.backend.model.entity.staff.StaffRole;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.service.staff.JwtService;

import lombok.Getter;

public class PlayerUserDetails implements UserDetails {

    private final User user;

    @Getter
    private final UUID staffId;

    @Getter
    private final StaffRole staffRole;

    @Getter
    private final String tokenScope;
    @Getter
    private final UUID applicationId;

    public PlayerUserDetails(User user) {
        this(user, null, null, null);
    }

    public PlayerUserDetails(User user, UUID staffId, StaffRole staffRole, String tokenScope) {
        this(user, staffId, staffRole, tokenScope, null);
    }

    private PlayerUserDetails(User user, UUID staffId, StaffRole staffRole, String tokenScope,
            UUID applicationId) {
        this.applicationId = applicationId;
        this.user = user;
        this.staffId = staffId;
        this.staffRole = staffRole;
        this.tokenScope = tokenScope;
    }

    public static PlayerUserDetails forApplication(User user, UUID applicationId) {
        return new PlayerUserDetails(user, null, null, null, applicationId);
    }

    public User getUser() {
        return user;
    }

    public static PlayerUserDetails require(PlayerUserDetails principal) {
        if (principal == null) {
            throw new UnauthorizedException("Player authentication required");
        }
        return principal;
    }

    public static PlayerUserDetails requireGameSession(PlayerUserDetails principal) {
        if (JwtService.SCOPE_WEB.equals(require(principal).tokenScope)) {
            throw new ForbiddenException("This needs a game session; website tokens are refused");
        }
        return principal;
    }

    public static Long idOrNull(PlayerUserDetails principal) {
        return principal == null ? null : principal.getUserId();
    }

    public Long getUserId() {
        return user.getId();
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ROLE_PLAYER"));
        if (staffRole != null) {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + staffRole.name()));
        }
        return authorities;
    }

    @Override
    public String getPassword() {
        return null;
    }

    @Override
    public String getUsername() {
        return user.getName();
    }

    @Override
    public boolean isEnabled() {
        return user.isActive() && !user.isBanned();
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return !user.isBanned();
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }
}
