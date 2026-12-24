package com.webmall.inventory.service;

import com.webmall.inventory.domain.ReceptionLine;
import com.webmall.inventory.domain.ReceptionStatus;
import com.webmall.inventory.repository.ReceptionLineRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The single place where stock on hand is calculated: for every POSTED reception line (a lot), what was received
 * minus everything the registered {@link LotOutflowSource}s say has left it. The per-lot view and the consolidated
 * inventory both come from here, and nothing stores a stock figure, so they cannot disagree.
 *
 * To take stock, call {@link #lockAndBalance} first: it locks the lots in FIFO order, so concurrent sales of the same
 * product queue up instead of both consuming the same units, and the balance it returns is the one you may spend.
 */
@Service
public class StockLedger {

    private final ReceptionLineRepository lines;
    private final ObjectProvider<LotOutflowSource> outflowSources;

    public StockLedger(ReceptionLineRepository lines, ObjectProvider<LotOutflowSource> outflowSources) {
        this.lines = lines;
        this.outflowSources = outflowSources;
    }

    Map<Long, BigDecimal> reservedByLot(Long companyId, List<LotBalance> balances) {
        if (balances.isEmpty()) return Map.of();
        List<Long> ids = balances.stream().map(b -> b.lot().getId()).toList();
        return reservedAt(companyId, ids, null);
    }

    Map<Long, BigDecimal> reservedAt(Long companyId, List<Long> ids, java.time.Instant at) {
        if (ids.isEmpty()) return Map.of();
        Map<Long, BigDecimal> reserved = new HashMap<>();
        for (LotOutflowSource source : outflowSources.orderedStream().toList()) {
            var quantities = at == null ? source.reservedByLot(companyId, ids) : source.reservedAt(companyId, ids, at);
            quantities.forEach((id, qty) -> reserved.merge(id, qty, BigDecimal::add));
        }
        return reserved;
    }

    /** Balances of the given lots (any company-scoped list). */
    @Transactional(readOnly = true)
    public List<LotBalance> balances(Long companyId, Collection<ReceptionLine> lots) {
        if (lots.isEmpty()) {
            return List.of();
        }
        List<Long> ids = lots.stream().map(ReceptionLine::getId).toList();
        var out = new java.util.EnumMap<LotOutflowSource.Kind, Map<Long, BigDecimal>>(LotOutflowSource.Kind.class);
        for (var kind : LotOutflowSource.Kind.values()) out.put(kind, new HashMap<>());
        for (LotOutflowSource source : outflowSources.orderedStream().toList()) {
            var quantities = out.get(source.kind());
            source.outflowByLot(companyId, ids).forEach((id, quantity) -> quantities.merge(id, quantity, BigDecimal::add));
        }
        return lots.stream().map(lot -> new LotBalance(lot,
                out.get(LotOutflowSource.Kind.ORDER).getOrDefault(lot.getId(), BigDecimal.ZERO),
                out.get(LotOutflowSource.Kind.TRANSFER).getOrDefault(lot.getId(), BigDecimal.ZERO),
                out.get(LotOutflowSource.Kind.DEFICIT).getOrDefault(lot.getId(), BigDecimal.ZERO))).toList();
    }

    /** All posted lots of the company with their balance, oldest first. {@code branchIds} null means every branch. */
    @Transactional(readOnly = true)
    public List<LotBalance> postedLots(Long companyId, Collection<Long> branchIds) {
        List<ReceptionLine> found = branchIds == null
                ? lines.findPostedLots(companyId)
                : branchIds.isEmpty() ? List.of() : lines.findPostedLotsInBranches(companyId, branchIds);
        return balances(companyId, found);
    }

    /**
     * Locks the posted lots of one product in one branch and returns their balances in FIFO order (oldest reception
     * first), empty lots included. Must run inside the transaction that will record the outflow. The status is
     * re-read after the lock, so a reception cancelled while we waited is never used.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public List<LotBalance> lockAndBalance(Long companyId, Long branchId, Long productId) {
        List<ReceptionLine> locked = lines.lockLots(companyId, branchId, productId).stream()
                .filter(l -> l.getReception().getStatus() == ReceptionStatus.POSTED)
                .sorted(Comparator.comparing((ReceptionLine l) -> l.getReception().getReceivedAt())
                        .thenComparing(ReceptionLine::getId))
                .toList();
        return balances(companyId, locked);
    }

    /** True when something has already left one of these lots (so the reception that created them cannot be undone). */
    @Transactional(readOnly = true)
    public boolean anyConsumed(Long companyId, Collection<ReceptionLine> lots) {
        return balances(companyId, lots).stream().anyMatch(b -> b.onHand().compareTo(b.lot().getQuantityReceived()) < 0);
    }
}
