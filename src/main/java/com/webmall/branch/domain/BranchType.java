package com.webmall.branch.domain;

/**
 * BRANCH = a business unit (the default one is created with the company); STORE = a physical point of sale;
 * WAREHOUSE = a stock-holding site. The portal shows them all as "branches" - the type only drives
 * which capabilities (POS, fulfillment, stock) make sense.
 */
public enum BranchType {
    BRANCH,
    STORE,
    WAREHOUSE
}
