package com.webmall.shared.security;

/**
 * Fine-grained capabilities checked by the application services. Roles are only bundles of permissions.
 * Permissions for modules that are not built yet are declared here so the role matrix is designed once.
 */
public enum Permission {
    // Merchant & business settings
    MERCHANT_VIEW, MERCHANT_MANAGE,
    // Locations (branches, stores, warehouses)
    LOCATION_VIEW, LOCATION_CREATE, LOCATION_UPDATE, LOCATION_STATUS,
    // Users and location assignments
    USER_VIEW, USER_MANAGE,
    // Catalog
    CATALOG_VIEW, CATALOG_MANAGE, CATEGORY_REQUEST,
    // Inventory
    INVENTORY_VIEW, INVENTORY_ADJUST, INVENTORY_TRANSFER, INVENTORY_COUNT,
    // Goods receipts with prices and costs (staff may only confirm quantities), and everything that shows costs
    RECEPTION_MANAGE, INVENTORY_COST_VIEW,
    // Orders & delivery
    ORDER_VIEW, ORDER_PROCESS, ORDER_CANCEL, ORDER_REFUND, DELIVERY_MANAGE,
    // Point of sale
    POS_SELL, POS_REFUND, POS_REGISTER_MANAGE,
    // Services & bookings
    BOOKING_VIEW, BOOKING_MANAGE, SERVICE_MANAGE,
    // Finance: VIEW sees the money accounts of the user's locations, RECORD enters money in/out and expenses,
    // MANAGE owns the books (accounts, chart, periods, reversals, reconciliation, statements)
    FINANCE_VIEW, FINANCE_RECORD, FINANCE_MANAGE, PAYOUT_MANAGE,
    // Communications
    COMMUNICATION_VIEW, COMMUNICATION_REPLY,
    // Reports
    REPORT_VIEW, REPORT_EXPORT
}
