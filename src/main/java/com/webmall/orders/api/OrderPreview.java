package com.webmall.orders.api;

import java.math.BigDecimal;
import java.util.List;

/**
 * The figures of an order form that is not saved yet, computed by the server with the same rules as a real order. The
 * portal shows these as the person types and never does tax maths itself.
 */
public record OrderPreview(String currency, boolean pricesIncludeTax, BigDecimal subtotalNet, BigDecimal taxTotal,
                           BigDecimal total, long units, List<Line> lines) {

    public record Line(Long variantId, BigDecimal unitPrice, BigDecimal taxRate, BigDecimal lineNet,
                       BigDecimal lineTax, BigDecimal lineTotal) {
    }
}
