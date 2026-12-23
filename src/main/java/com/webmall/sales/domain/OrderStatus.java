package com.webmall.sales.domain;

/**
 * PLACED: stock reserved, nothing shipped. PARTIALLY_SHIPPED / SHIPPED are set by shipments. CANCELLED gives the
 * reserved stock back and is only possible before anything shipped.
 */
public enum OrderStatus {
    PLACED,
    PARTIALLY_SHIPPED,
    SHIPPED,
    CANCELLED
}
