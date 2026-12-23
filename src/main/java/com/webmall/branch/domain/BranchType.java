package com.webmall.branch.domain;

/**
 * What an operational establishment is. Every company gets one HEADQUARTERS at onboarding (the default branch);
 * the type describes the establishment and does not change the inventory rules.
 */
public enum BranchType {
    HEADQUARTERS,
    OFFICE,
    WAREHOUSE,
    RETAIL_STORE,
    DISTRIBUTION_CENTER,
    FULFILLMENT_CENTER,
    PICKUP_POINT
}
