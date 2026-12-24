package com.webmall.inventory.service;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;

/**
 * A module that takes quantity out of stock lots (order allocations, transfers out, deficit adjustments) registers one
 * of these as a Spring bean. {@link StockLedger} adds every source up, so "what is left in a lot" is calculated in one
 * place and a new way of consuming stock can never be forgotten by the inventory views.
 */
public interface LotOutflowSource {

    enum Kind { ORDER, TRANSFER, DEFICIT }

    Kind kind();

    /** Units already deducted from availability but still awaiting dispatch. */
    default Map<Long, BigDecimal> reservedByLot(Long companyId, Collection<Long> lotIds) {
        return Map.of();
    }

    default Map<Long, BigDecimal> reservedAt(Long companyId, Collection<Long> lotIds, java.time.Instant at) {
        return Map.of();
    }

    /** Quantity that has left each of the given lots (lot id to quantity); lots with no outflow may be omitted. */
    Map<Long, BigDecimal> outflowByLot(Long companyId, Collection<Long> lotIds);
}
