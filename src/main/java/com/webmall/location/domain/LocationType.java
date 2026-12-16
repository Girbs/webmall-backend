package com.webmall.location.domain;

/**
 * BRANCH = a business unit (the default one is created with the merchant); STORE = a physical point of sale;
 * WAREHOUSE = a stock-holding site. The portal shows them all as "locations" - the type only drives
 * which capabilities (POS, fulfillment, stock) make sense.
 */
public enum LocationType {
    BRANCH,
    STORE,
    WAREHOUSE
}
