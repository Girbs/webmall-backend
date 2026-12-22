package com.webmall.identity.security;

import com.webmall.identity.domain.CompanyUser;
import com.webmall.identity.domain.PermissionDefinition;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.Permission;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Builds the server-side {@link CompanyContext} of a company membership. The permissions come from the member's
 * permission set in the database. A membership whose permission set has no portal role (for example
 * STANDARD_CUSTOMER) gets no context, so it can never act in the Merchant Portal.
 */
public final class CompanyContexts {

    private CompanyContexts() {
    }

    /** The context of an ACTIVE membership that may use the portal; empty otherwise. */
    public static Optional<CompanyContext> of(CompanyUser membership) {
        if (!membership.isActive()) {
            return Optional.empty();
        }
        return membership.portalRole().map(role -> new CompanyContext(
                membership.getUser().getId(), membership.getCompanyId(), membership.getUser().getEmail(),
                membership.getUser().getFullName(), role, permissionsOf(membership), membership.getBranchIds()));
    }

    private static Set<Permission> permissionsOf(CompanyUser membership) {
        return membership.getPermissionSet().getPermissions().stream()
                .map(PermissionDefinition::getCode)
                .map(Permission::fromCode)
                .flatMap(Optional::stream)
                .collect(Collectors.toSet());
    }
}
