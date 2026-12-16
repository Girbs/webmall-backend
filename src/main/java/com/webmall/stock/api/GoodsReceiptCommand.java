package com.webmall.stock.api;

import java.math.BigDecimal;
import java.util.List;

/**
 * Goods that physically arrived, posted into stock by the receiving module. {@code unitCost} is the landed cost of
 * one unit; null means "not known", and the location's current average (or the declared cost) is used instead.
 */
public record GoodsReceiptCommand(Long locationId, String reference, String note, String sourceType, Long sourceId,
                                  String batchId, List<Line> lines) {

    public record Line(Long variantId, long quantity, BigDecimal unitCost) {
    }
}
