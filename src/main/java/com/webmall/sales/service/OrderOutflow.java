package com.webmall.sales.service;

import com.webmall.inventory.service.LotOutflowSource;
import com.webmall.sales.repository.OrderLineRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * Stock reserved by orders. Registered with the inventory ledger, so every stock view, transfer, count and later sale
 * sees an order's units as gone the moment it is placed; cancelling the order gives them back.
 */
@Component
public class OrderOutflow implements LotOutflowSource {

    private final OrderLineRepository lines;

    public OrderOutflow(OrderLineRepository lines) {
        this.lines = lines;
    }

    @Override
    public Kind kind() {
        return Kind.ORDER;
    }

    @Override
    public Map<Long, BigDecimal> reservedByLot(Long companyId, Collection<Long> lotIds) {
        return reservations(lines.pendingDispatch(companyId, lotIds));
    }

    @Override
    public Map<Long, BigDecimal> reservedAt(Long companyId, Collection<Long> lotIds, java.time.Instant at) {
        return reservations(lines.pendingAt(companyId, lotIds, at));
    }

    private Map<Long, BigDecimal> reservations(java.util.List<Object[]> rows) {
        Map<Long, BigDecimal> reserved = new HashMap<>();
        for (Object[] row : rows) {
            BigDecimal shipped = row[2] == null ? BigDecimal.ZERO : (BigDecimal) row[2];
            reserved.merge((Long) row[0], ((BigDecimal) row[1]).subtract(shipped), BigDecimal::add);
        }
        return reserved;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> outflowByLot(Long companyId, Collection<Long> lotIds) {
        Map<Long, BigDecimal> out = new HashMap<>();
        for (Object[] row : lines.outflowByLot(companyId, lotIds)) {
            out.put((Long) row[0], (BigDecimal) row[1]);
        }
        return out;
    }
}
