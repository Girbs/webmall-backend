package com.webmall.shared.security;

import java.util.Arrays;
import java.util.Optional;

/**
 * Fine-grained capabilities checked by the application services. They are granted through the database
 * ({@code permission_set_permission}); {@code permission.code} equals the constant name. A permission that no
 * migration has seeded is never granted, and a seeded code unknown to the application is ignored.
 * Each module adds its permissions here together with the migration that seeds them.
 */
public enum Permission {
    // Company & business settings
    COMPANY_VIEW, COMPANY_MANAGE,
    // Branches (branches, stores, warehouses)
    BRANCH_VIEW, BRANCH_CREATE, BRANCH_UPDATE, BRANCH_STATUS,
    // Users and branch assignments
    USER_VIEW, USER_MANAGE;

    public static Optional<Permission> fromCode(String code) {
        return Arrays.stream(values()).filter(p -> p.name().equals(code)).findFirst();
    }
}
