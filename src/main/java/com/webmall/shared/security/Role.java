package com.webmall.shared.security;

import java.util.Arrays;
import java.util.Optional;

/**
 * The portal-facing label of a company membership. What a member may actually do is decided by the permission set
 * stored in the database (see {@link Permission}); each role is simply the name the portal shows for one standard
 * permission set. A permission set with no role here (for example STANDARD_CUSTOMER) gives no merchant-portal access.
 */
public enum Role {
    /** Full access to the company: configuration, users, every branch. */
    OWNER("STANDARD_COMPANY_OWNER"),
    /** Operational management of the branches they are assigned to. */
    MANAGER("MERCHANT_MANAGER"),
    /** Limited day-to-day operations in the branches they are assigned to. */
    STAFF("MERCHANT_STAFF");

    private final String permissionSetCode;

    Role(String permissionSetCode) {
        this.permissionSetCode = permissionSetCode;
    }

    /** Code of the {@code permission_set} row this role stands for. */
    public String permissionSetCode() {
        return permissionSetCode;
    }

    public static Optional<Role> fromPermissionSetCode(String code) {
        return Arrays.stream(values()).filter(r -> r.permissionSetCode.equals(code)).findFirst();
    }
}
