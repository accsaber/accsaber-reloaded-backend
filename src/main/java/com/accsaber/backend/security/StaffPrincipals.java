package com.accsaber.backend.security;

import java.util.UUID;

import org.springframework.security.core.Authentication;

import com.accsaber.backend.exception.UnauthorizedException;
import com.accsaber.backend.model.entity.staff.StaffRole;

public final class StaffPrincipals {

    private StaffPrincipals() {
    }

    public static UUID staffIdOf(Authentication auth) {
        Object p = principalOf(auth);
        if (p instanceof StaffUserDetails s) {
            return s.getStaffUser().getId();
        }
        if (p instanceof PlayerUserDetails player && player.getStaffId() != null) {
            return player.getStaffId();
        }
        throw new UnauthorizedException("Staff authentication required");
    }

    public static Long linkedUserIdOf(Authentication auth) {
        Object p = principalOf(auth);
        if (p instanceof StaffUserDetails s) {
            return s.getLinkedUserId();
        }
        if (p instanceof PlayerUserDetails player) {
            return player.getUserId();
        }
        return null;
    }

    public static StaffRole roleOf(Authentication auth) {
        StaffRole role = roleOfPrincipal(principalOf(auth));
        if (role == null) {
            throw new UnauthorizedException("Staff role not present");
        }
        return role;
    }

    public static Long viewerIdOf(Authentication auth) {
        return auth != null ? linkedUserIdOf(auth) : null;
    }

    public static boolean isStaff(Authentication auth) {
        return roleOrNull(auth) != null;
    }

    public static boolean canViewCampaignDrafts(Authentication auth) {
        StaffRole role = roleOrNull(auth);
        return role == StaffRole.ADMIN || role == StaffRole.CAMPAIGN_CURATOR;
    }

    private static StaffRole roleOrNull(Authentication auth) {
        return auth == null ? null : roleOfPrincipal(auth.getPrincipal());
    }

    private static StaffRole roleOfPrincipal(Object p) {
        if (p instanceof StaffUserDetails s) {
            return s.getStaffUser().getRole();
        }
        if (p instanceof PlayerUserDetails player) {
            return player.getStaffRole();
        }
        return null;
    }

    private static Object principalOf(Authentication auth) {
        if (auth == null) {
            throw new UnauthorizedException("Authentication required");
        }
        return auth.getPrincipal();
    }
}
