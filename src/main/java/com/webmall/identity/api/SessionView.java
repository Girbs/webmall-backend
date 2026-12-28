package com.webmall.identity.api;

import com.webmall.shared.security.Permission;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the portal needs to know about the signed-in user: identity, whether they own the company, their effective
 * permissions (anywhere), the company-wide ones (only the owner's global set grants these: creating branches, the
 * business profile, roles and permission sets) and, per branch, the role held there and what it grants.
 */
public record SessionView(Long userId, Long companyId, String email, String fullName, boolean owner,
                          Set<Permission> permissions, Set<Permission> companyPermissions, List<Long> branchIds,
                          Map<Long, BranchRole> branchRoles, boolean mockAuthentication, Set<String> features) {

    public record BranchRole(String roleName, Set<Permission> permissions) {
    }
}
