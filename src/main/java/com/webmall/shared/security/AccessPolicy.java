package com.webmall.shared.security;

import com.webmall.shared.exception.ForbiddenException;
import org.springframework.stereotype.Component;

/**
 * Backend authorization checks used by the application services. The frontend hides what a user cannot do, but this
 * class is what actually enforces it.
 */
@Component
public class AccessPolicy {

    /** The permission is held somewhere in the company (use for company-wide operations). */
    public CompanyContext requirePermission(Permission permission) {
        CompanyContext context = CompanyContextHolder.require();
        if (!context.can(permission)) {
            throw new ForbiddenException("You do not have the permission: " + permission);
        }
        return context;
    }

    /** The permission is held in this very branch (the owner holds it in every branch of the company). */
    public CompanyContext requireBranchPermission(Permission permission, Long branchId) {
        CompanyContext context = CompanyContextHolder.require();
        if (!context.can(permission, branchId)) {
            throw new ForbiddenException("You do not have the permission " + permission + " in this branch");
        }
        return context;
    }

    /** Where the permission is held: everywhere for the owner, otherwise the branches whose role grants it. */
    public BranchScope branchScope(Permission permission) {
        CompanyContext context = CompanyContextHolder.require();
        if (context.ownerPermissions().contains(permission)) {
            return new BranchScope(true, java.util.Set.of());
        }
        java.util.Set<Long> ids = context.branches().values().stream()
                .filter(access -> access.permissions().contains(permission))
                .map(CompanyContext.BranchAccess::branchId)
                .collect(java.util.stream.Collectors.toSet());
        if (ids.isEmpty()) {
            throw new ForbiddenException("You do not have the permission: " + permission);
        }
        return new BranchScope(false, ids);
    }

    /**
     * The permission is held company-wide, through the owner's global permission set. For operations that belong to
     * no single branch (creating a branch, the company profile, roles and permission sets): a branch-level role can
     * never grant them, however it is configured.
     */
    public CompanyContext requireCompanyPermission(Permission permission) {
        CompanyContext context = CompanyContextHolder.require();
        if (!context.ownerPermissions().contains(permission)) {
            throw new ForbiddenException("You do not have the company-wide permission: " + permission);
        }
        return context;
    }
}
