package com.webmall.shared.security;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Who is calling, resolved on the server. The company id, the permissions and the branch scope come from here
 * and are never read from request parameters, so one company cannot ask for another company's data.
 *
 * @param userId      the person (app_user id)
 * @param permissions what the member's permission set grants, read from the database
 * @param branchIds   branches a MANAGER/STAFF member is assigned to; ignored for OWNER (all branches)
 */
public record CompanyContext(Long userId, Long companyId, String email, String fullName, Role role,
                              Set<Permission> permissions, Set<Long> branchIds) {

    public CompanyContext {
        EnumSet<Permission> granted = EnumSet.noneOf(Permission.class);
        if (permissions != null) {
            granted.addAll(permissions);
        }
        permissions = Collections.unmodifiableSet(granted);
        branchIds = branchIds == null ? Set.of() : Set.copyOf(branchIds);
    }

    public boolean isOwner() {
        return role == Role.OWNER;
    }

    public boolean can(Permission permission) {
        return permissions.contains(permission);
    }

    /** True when this user may work in the given branch (owners: every branch of their company). */
    public boolean canAccessBranch(Long branchId) {
        return isOwner() || branchIds.contains(branchId);
    }
}
