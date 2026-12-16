package com.webmall.shared.security;

import java.util.Set;

/**
 * Who is calling, resolved on the server. The merchant id and location scope come from here and are never
 * read from request parameters, so one merchant cannot ask for another merchant's data.
 *
 * @param locationIds locations a MANAGER/STAFF user is assigned to; ignored for OWNER (all locations)
 */
public record MerchantContext(Long userId, Long merchantId, String email, String fullName, Role role,
                              Set<Long> locationIds) {

    public MerchantContext {
        locationIds = locationIds == null ? Set.of() : Set.copyOf(locationIds);
    }

    public boolean isOwner() {
        return role == Role.OWNER;
    }

    public boolean can(Permission permission) {
        return RolePermissions.grants(role, permission);
    }

    /** True when this user may work in the given location (owners: every location of their merchant). */
    public boolean canAccessLocation(Long locationId) {
        return isOwner() || locationIds.contains(locationId);
    }
}
