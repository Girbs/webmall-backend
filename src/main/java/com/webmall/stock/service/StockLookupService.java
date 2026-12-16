package com.webmall.stock.service;

import com.webmall.stock.api.StockLookup;
import com.webmall.stock.repository.StockLevelRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/** {@link StockLookup} implementation: always filters by merchant, so other modules cannot cross tenants. */
@Service
@Transactional(readOnly = true)
public class StockLookupService implements StockLookup {

    private final StockLevelRepository levels;

    public StockLookupService(StockLevelRepository levels) {
        this.levels = levels;
    }

    @Override
    public long quantityOf(Long merchantId, Long locationId, Long variantId) {
        return levels.findByMerchantIdAndLocationIdAndVariantId(merchantId, locationId, variantId)
                .map(s -> s.getQuantity()).orElse(0L);
    }

    @Override
    public Map<Long, Level> levelsAt(Long merchantId, Long locationId, Collection<Long> variantIds) {
        Map<Long, Level> found = new HashMap<>();
        if (variantIds.isEmpty()) {
            return found;
        }
        levels.findByMerchantIdAndLocationIdAndVariantIdIn(merchantId, locationId, variantIds)
                .forEach(s -> found.put(s.getVariantId(), new Level(s.getQuantity(), s.getReservedQuantity())));
        return found;
    }

    @Override
    public Map<Long, Long> totalsByVariant(Long merchantId, Collection<Long> locationIds, Collection<Long> variantIds) {
        Map<Long, Long> totals = new HashMap<>();
        if (locationIds.isEmpty() || variantIds.isEmpty()) {
            return totals;
        }
        for (Object[] row : levels.totalsByVariant(merchantId, locationIds, variantIds)) {
            totals.put((Long) row[0], ((Number) row[1]).longValue());
        }
        return totals;
    }
}
