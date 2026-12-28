package com.webmall.identity.security;

import com.webmall.identity.domain.CompanyUser;
import com.webmall.identity.domain.PermissionSet;
import com.webmall.identity.domain.UserBranch;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContext.BranchAccess;
import com.webmall.shared.security.Permission;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Builds the server-side {@link CompanyContext} of a company membership from the database: the owner's global
 * permission set, and the role held at each active branch assignment. Inactive roles, permission sets and permissions
 * grant nothing. A membership that is neither owner nor assigned to any branch gets no context at all, so it can never
 * act in the Merchant Portal.
 */
public final class CompanyContexts {

    private CompanyContexts() {
    }

    /** The context of an ACTIVE membership that holds some authority; empty otherwise. */
    public static Optional<CompanyContext> of(CompanyUser membership) {
        if (membership.getActivationExpiresAt() != null || !membership.isActive() || membership.getUser().getStatus() != RecordStatus.ACTIVE) {
            return Optional.empty();
        }
        boolean owner = membership.isOwner() && membership.getPermissionSet().getStatus() == RecordStatus.ACTIVE;
        Set<Permission> ownerPermissions = owner ? permissionsOf(Set.of(membership.getPermissionSet())) : Set.of();

        Map<Long, BranchAccess> branches = new HashMap<>();
        for (UserBranch assignment : membership.getBranches()) {
            if (assignment.isActive() && assignment.getRole().getStatus() == RecordStatus.ACTIVE) {
                branches.put(assignment.getBranchId(), new BranchAccess(assignment.getBranchId(),
                        assignment.getRole().getName(), permissionsOf(assignment.getRole().getPermissionSets())));
            }
        }
        if (!owner && branches.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new CompanyContext(membership.getUser().getId(), membership.getCompanyId(),
                membership.getUser().getEmail(), membership.getUser().getFullName(), owner, ownerPermissions, branches, Set.of()));
    }

    public static Set<Permission> permissionsOf(Collection<PermissionSet> sets) {
        return sets.stream()
                .filter(set -> set.getStatus() == RecordStatus.ACTIVE)
                .flatMap(set -> set.getPermissions().stream())
                .filter(p -> p.getStatus() == RecordStatus.ACTIVE)
                .map(p -> Permission.fromDeveloperName(p.getDeveloperName()))
                .flatMap(Optional::stream)
                .collect(Collectors.toSet());
    }
}
