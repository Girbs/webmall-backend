package com.webmall.receiving.service;

import com.webmall.receiving.repository.ReceptionRepository;
import com.webmall.stock.api.IncomingStockLookup;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tells the stock overview what open receptions still expect (stock never depends on receiving). */
@Service
@Transactional(readOnly = true)
public class ReceivingIncomingLookup implements IncomingStockLookup {

    private final ReceptionRepository receptions;

    public ReceivingIncomingLookup(ReceptionRepository receptions) {
        this.receptions = receptions;
    }

    @Override
    public Map<String, Incoming> incoming(Long merchantId, Collection<Long> locationIds) {
        Map<String, Incoming> found = new LinkedHashMap<>();
        if (locationIds.isEmpty()) {
            return found;
        }
        for (Object[] row : receptions.openLines(merchantId, locationIds)) {
            Long locationId = (Long) row[0];
            Long variantId = (Long) row[1];
            long units = ((Number) row[5]).longValue();
            Source source = new Source((Long) row[2], (String) row[3], String.valueOf(row[4]), units);
            found.merge(IncomingStockLookup.key(locationId, variantId),
                    new Incoming(locationId, variantId, units, List.of(source)),
                    (a, b) -> {
                        List<Source> all = new ArrayList<>(a.sources());
                        all.addAll(b.sources());
                        return new Incoming(locationId, variantId, a.units() + b.units(), all);
                    });
        }
        return found;
    }
}
