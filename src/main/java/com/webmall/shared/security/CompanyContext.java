package com.webmall.shared.security;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Who is calling, resolved on the server. The company id, the permissions and the branch scope come from here and are
 * never read from request parameters, so one company cannot ask for another company's data.
 *
 * Authority comes from two places: the company owner's global permission set ({@code ownerPermissions}, valid in every
 * branch of the company) and, for employees, the role they hold at each branch ({@code branches}).
 *
 * @param userId           the person (app_user id)
 * @param ownerPermissions permissions of the Standard Company Owner set; empty unless {@code owner}
 * @param branches         branch id to what the employee may do there
 */
public record CompanyContext(Long userId, Long companyId, String email, String fullName, boolean owner,
                              Set<Permission> ownerPermissions, Map<Long, BranchAccess> branches, Set<String> features) {

    /** What one employee may do in one branch: the role they hold there and the permissions it grants. */
    public record BranchAccess(Long branchId, String roleName, Set<Permission> permissions) {
        public BranchAccess {
            permissions = Collections.unmodifiableSet(
                    permissions.isEmpty() ? EnumSet.noneOf(Permission.class) : EnumSet.copyOf(permissions));
        }
    }

    public CompanyContext {
        ownerPermissions = owner && !ownerPermissions.isEmpty()
                ? Collections.unmodifiableSet(EnumSet.copyOf(ownerPermissions))
                : Set.of();
        branches = Map.copyOf(branches);
    }

    public boolean isOwner() {
        return owner;
    }

    /** True when the user holds the permission somewhere (company-wide as owner, or at any branch). */
    public boolean can(Permission permission) {
        return ownerPermissions.contains(permission)
                || branches.values().stream().anyMatch(b -> b.permissions().contains(permission));
    }

    /** True when the user holds the permission in this branch (the owner in every branch of the company). */
    public boolean can(Permission permission, Long branchId) {
        BranchAccess access = branches.get(branchId);
        return ownerPermissions.contains(permission) || access != null && access.permissions().contains(permission);
    }

    /** True when the user may work in the given branch at all (owners: every branch of their company). */
    public boolean canAccessBranch(Long branchId) {
        return owner || branches.containsKey(branchId);
    }

    public Set<Long> branchIds() {
        return branches.keySet();
    }

    /** Every permission the user holds anywhere; used to prevent granting more than the grantor has. */
    public Set<Permission> permissions() {
        Set<Permission> all = EnumSet.noneOf(Permission.class);
        all.addAll(ownerPermissions);
        branches.values().forEach(b -> all.addAll(b.permissions()));
        return all;
    }
}
