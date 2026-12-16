package com.webmall.shared.security;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static com.webmall.shared.security.Permission.*;

/** Role -> permission matrix. Location scoping (which branches a MANAGER/STAFF may touch) is enforced separately. */
public final class RolePermissions {

    private static final Set<Permission> STAFF_SET = EnumSet.of(
            MERCHANT_VIEW, LOCATION_VIEW, CATALOG_VIEW, INVENTORY_VIEW, INVENTORY_ADJUST,
            ORDER_VIEW, ORDER_PROCESS, DELIVERY_MANAGE, POS_SELL, BOOKING_VIEW,
            COMMUNICATION_VIEW, COMMUNICATION_REPLY);

    private static final Set<Permission> MANAGER_SET;

    static {
        MANAGER_SET = EnumSet.copyOf(STAFF_SET);
        MANAGER_SET.addAll(EnumSet.of(
                LOCATION_UPDATE, USER_VIEW, CATALOG_MANAGE, CATEGORY_REQUEST, INVENTORY_TRANSFER, INVENTORY_COUNT,
                RECEPTION_MANAGE, INVENTORY_COST_VIEW,
                ORDER_CANCEL, ORDER_REFUND, POS_REFUND, POS_REGISTER_MANAGE, BOOKING_MANAGE, SERVICE_MANAGE,
                FINANCE_VIEW, FINANCE_RECORD, REPORT_VIEW, REPORT_EXPORT));
    }

    private static final Map<Role, Set<Permission>> MATRIX = Map.of(
            Role.OWNER, EnumSet.allOf(Permission.class),
            Role.MANAGER, MANAGER_SET,
            Role.STAFF, STAFF_SET);

    private RolePermissions() {
    }

    public static Set<Permission> of(Role role) {
        return MATRIX.get(role);
    }

    public static boolean grants(Role role, Permission permission) {
        return MATRIX.get(role).contains(permission);
    }
}
