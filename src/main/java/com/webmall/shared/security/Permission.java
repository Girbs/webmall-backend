package com.webmall.shared.security;

import java.util.Arrays;
import java.util.Optional;

/**
 * Atomic capabilities checked by the application services. They are granted through the database
 * ({@code permission_set_permission}); {@code permission.developer_name} equals the constant name. A permission that
 * no migration has seeded is never granted, and a seeded name unknown to the application is ignored, so merchants can
 * combine existing permissions but can never invent executable ones.
 * Each module adds its permissions here together with the migration that seeds them.
 */
public enum Permission {
    // Company and organisation
    COMPANY_VIEW, COMPANY_MANAGE,
    BRANCH_VIEW, BRANCH_CREATE, BRANCH_UPDATE, BRANCH_STATUS,
    // People and authorization
    USER_VIEW, USER_MANAGE, ROLE_MANAGE, PERMISSION_SET_MANAGE;

    public static Optional<Permission> fromDeveloperName(String developerName) {
        return Arrays.stream(values()).filter(p -> p.name().equals(developerName)).findFirst();
    }
}
