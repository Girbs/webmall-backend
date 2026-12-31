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
    USER_VIEW, USER_MANAGE, ROLE_MANAGE, PERMISSION_SET_MANAGE,
    // Catalog
    PRODUCT_VIEW, PRODUCT_MANAGE, SUPPLIER_VIEW, SUPPLIER_MANAGE,
    // Inventory
    RECEPTION_VIEW, RECEPTION_MANAGE, INVENTORY_VIEW, TRANSFER_VIEW, TRANSFER_MANAGE,
    STOCK_COUNT_VIEW, STOCK_COUNT_MANAGE, STOCK_ADJUSTMENT_MANAGE,
    // Sales (what customers ordered from the company)
    ORDER_VIEW, ORDER_MANAGE, SHIPMENT_VIEW, SHIPMENT_MANAGE, PAYMENT_VIEW, PAYMENT_MANAGE,
    // Real estate
    PROPERTY_VIEW, PROPERTY_MANAGE,
    // Customer (granted by the STANDARD_CUSTOMER set, never to a merchant role)
    ORDER_PLACE;

    public static Optional<Permission> fromDeveloperName(String developerName) {
        return Arrays.stream(values()).filter(p -> p.name().equals(developerName)).findFirst();
    }
}
