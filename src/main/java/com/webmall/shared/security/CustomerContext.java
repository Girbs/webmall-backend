package com.webmall.shared.security;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Who is shopping, resolved on the server. A customer belongs to no company: the context carries the person and what
 * the customer's permission set allows, and an order names the company it is placed with.
 *
 * @param userId     the person (app_user id)
 * @param customerId the customer profile of that person
 */
public record CustomerContext(Long userId, Long customerId, String email, String fullName, Set<Permission> permissions) {

    public CustomerContext {
        permissions = Collections.unmodifiableSet(
                permissions.isEmpty() ? EnumSet.noneOf(Permission.class) : EnumSet.copyOf(permissions));
    }

    public boolean can(Permission permission) {
        return permissions.contains(permission);
    }
}
