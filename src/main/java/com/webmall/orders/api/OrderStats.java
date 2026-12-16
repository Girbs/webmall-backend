package com.webmall.orders.api;

import java.math.BigDecimal;
import java.util.List;

/** Headline numbers of the orders the caller may see: how many in each status, and what is still to be paid. */
public record OrderStats(String currency, List<StatusTotal> statuses, BigDecimal unpaidTotal) {

    public record StatusTotal(String status, long orders, BigDecimal value) {
    }
}
