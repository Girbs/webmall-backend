package com.webmall.stock.api;

import java.util.List;

/** Outcome of a receipt, transfer or count: the id that groups its movements and the resulting stock rows. */
public record StockOperationResult(String batchId, List<StockView> stock) {
}
