package com.webmall.inventory.service;

import com.webmall.inventory.repository.StockTransferLineRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/** Stock that left its lots through a transfer (in transit or received); cancelling a transfer gives it back. */
@Component
public class TransferOutflow implements LotOutflowSource {

    private final StockTransferLineRepository lines;

    public TransferOutflow(StockTransferLineRepository lines) {
        this.lines = lines;
    }

    @Override
    public Kind kind() {
        return Kind.TRANSFER;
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
