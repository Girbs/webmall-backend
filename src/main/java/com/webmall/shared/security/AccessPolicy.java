package com.webmall.shared.security;

import com.webmall.shared.exception.ForbiddenException;
import org.springframework.stereotype.Component;

import java.util.Collection;

/**
 * Backend authorization checks used by the application services. The frontend hides what a role cannot do,
 * but this class is what actually enforces it.
 */
@Component
public class AccessPolicy {

    public MerchantContext requirePermission(Permission permission) {
        MerchantContext context = MerchantContextHolder.require();
        if (!context.can(permission)) {
            throw new ForbiddenException("Your role does not allow: " + permission);
        }
        return context;
    }

    /** Permission check plus location scope: managers and staff may only act on their assigned locations. */
    public MerchantContext requireLocationAccess(Permission permission, Long locationId) {
        MerchantContext context = requirePermission(permission);
        if (!context.canAccessLocation(locationId)) {
            throw new ForbiddenException("You are not assigned to this location");
        }
        return context;
    }

    /** Subset of the given location ids the current user may see (owners: all). */
    public boolean canSeeAll(MerchantContext context, Collection<Long> locationIds) {
        return context.isOwner() || context.locationIds().containsAll(locationIds);
    }
}
