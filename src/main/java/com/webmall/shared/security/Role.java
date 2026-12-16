package com.webmall.shared.security;

/**
 * Initial role set. Deliberately small: permissions (see {@link Permission}) are what the code checks,
 * so new roles can be added later by mapping them to permissions in {@link RolePermissions}.
 */
public enum Role {
    /** Full access to the enterprise: configuration, users, every location. */
    OWNER,
    /** Operational management of the locations they are assigned to. */
    MANAGER,
    /** Limited day-to-day operations in the locations they are assigned to. */
    STAFF
}
