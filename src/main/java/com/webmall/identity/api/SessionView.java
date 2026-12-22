package com.webmall.identity.api;

import com.webmall.shared.security.Permission;
import com.webmall.shared.security.Role;

import java.util.List;
import java.util.Set;

/** What the portal needs to know about the signed-in user: identity, role, effective permissions, scope. */
public record SessionView(Long userId, Long companyId, String email, String fullName, Role role,
                          Set<Permission> permissions, List<Long> branchIds, boolean mockAuthentication) {
}
