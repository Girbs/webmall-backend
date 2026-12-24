package com.webmall.inventory.service;

import com.webmall.inventory.repository.StockAdjustmentItemRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/** Stock written off by a deficit adjustment. Registered with the ledger, so every stock view sees it at once. */
@Component
public class AdjustmentOutflow implements LotOutflowSource {

    private final StockAdjustmentItemRepository items;

    public AdjustmentOutflow(StockAdjustmentItemRepository items) {
        this.items = items;
    }

    @Override
    public Kind kind() {
        return Kind.DEFICIT;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> outflowByLot(Long companyId, Collection<Long> lotIds) {
        Map<Long, BigDecimal> out = new HashMap<>();
        for (Object[] row : items.deficitByLot(companyId, lotIds)) {
            out.put((Long) row[0], (BigDecimal) row[1]);
        }
        return out;
    }
}
