package com.webmall.shared.security;

import com.webmall.shared.exception.ForbiddenException;
import org.springframework.stereotype.Component;

/**
 * Backend authorization checks used by the application services. The frontend hides what a role cannot do,
 * but this class is what actually enforces it.
 */
@Component
public class AccessPolicy {

    public CompanyContext requirePermission(Permission permission) {
        CompanyContext context = CompanyContextHolder.require();
        if (!context.can(permission)) {
            throw new ForbiddenException("Your role does not allow: " + permission);
        }
        return context;
    }

    /** Permission check plus branch scope: managers and staff may only act on their assigned branches. */
    public CompanyContext requireBranchAccess(Permission permission, Long branchId) {
        CompanyContext context = requirePermission(permission);
        if (!context.canAccessBranch(branchId)) {
            throw new ForbiddenException("You are not assigned to this branch");
        }
        return context;
    }
}
