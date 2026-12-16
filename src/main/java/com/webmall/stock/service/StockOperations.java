package com.webmall.stock.service;

import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.finance.Money;
import com.webmall.shared.security.MerchantContext;
import com.webmall.stock.domain.MovementType;
import com.webmall.stock.domain.StockLevel;
import com.webmall.stock.domain.StockMovement;
import com.webmall.stock.repository.StockLevelRepository;
import com.webmall.stock.repository.StockMovementRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The only place where stock quantities and costs change (ADR-6, ADR-9). Each change locks the stock row, refuses to
 * go below zero or below the reserved units, keeps the weighted average cost and writes the movement line in the
 * same transaction, so the level, its value and its history can never disagree. Callers must already be inside a
 * transaction.
 *
 * <p>Costing (weighted average): units that come in at cost c raise the average to
 * (units x average + incoming x c) / (units + incoming); units that go out leave at the current average, which
 * therefore does not change. At zero units the last average is kept.
 */
@Component
class StockOperations {

    /**
     * One planned change. Either {@code delta} (add/remove units) or {@code counted} (the new absolute quantity)
     * is set. {@code unitCost} is the cost of incoming units when known (a goods receipt, a transfer in);
     * {@code fallbackCost} (the declared catalog cost) is used for incoming units of unknown cost only when the
     * location has no average yet. {@code label} is only used in error messages (the SKU).
     */
    record Change(Long locationId, Long variantId, MovementType type, Long delta, Long counted, String reason,
                  String label, BigDecimal unitCost, BigDecimal fallbackCost, String sourceType, Long sourceId) {

        static Change of(Long locationId, Long variantId, MovementType type, long delta, String reason, String label) {
            return new Change(locationId, variantId, type, delta, null, reason, label, null, null, null, null);
        }

        static Change count(Long locationId, Long variantId, long counted, String label) {
            return new Change(locationId, variantId, MovementType.COUNT, null, counted, null, label, null, null,
                    null, null);
        }

        Change costed(BigDecimal cost, BigDecimal fallback) {
            return new Change(locationId, variantId, type, delta, counted, reason, label, cost, fallback, sourceType,
                    sourceId);
        }

        Change from(String source, Long id) {
            return new Change(locationId, variantId, type, delta, counted, reason, label, unitCost, fallbackCost,
                    source, id);
        }
    }

    /** What one change did: the saved level, the signed number of units and the unit cost used. */
    record Applied(StockLevel level, long difference, BigDecimal unitCost) {
    }

    private final StockLevelRepository levels;
    private final StockMovementRepository movements;

    StockOperations(StockLevelRepository levels, StockMovementRepository movements) {
        this.levels = levels;
        this.movements = movements;
    }

    /**
     * Applies all changes in a fixed (location, variant) order. Two operations that touch the same rows therefore
     * always lock them in the same order, which rules out deadlocks. Returns what changed.
     */
    List<Applied> applyAll(MerchantContext ctx, List<Change> changes, String reference, String note, String batchId) {
        return changes.stream()
                .sorted(Comparator.comparing(Change::locationId).thenComparing(Change::variantId))
                .map(change -> apply(ctx, change, reference, note, batchId))
                .flatMap(Optional::stream)
                .toList();
    }

    /**
     * Takes units out of {@code fromId} at its average cost (the transfer leaves the source). Returns the unit cost
     * per variant, which the receiving side must use so no value appears or disappears in transit.
     */
    Map<Long, BigDecimal> dispatch(MerchantContext ctx, Long fromId, Map<Long, Long> quantities,
                                   Map<Long, String> labels, String reference, String note, String batchId,
                                   String sourceType, Long sourceId, List<Applied> done) {
        Map<Long, BigDecimal> costs = new TreeMap<>();
        for (Map.Entry<Long, Long> line : new TreeMap<>(quantities).entrySet()) {
            Applied out = apply(ctx, Change.of(fromId, line.getKey(), MovementType.TRANSFER_OUT, -line.getValue(),
                    null, labels.get(line.getKey())).from(sourceType, sourceId), reference, note, batchId)
                    .orElseThrow();
            costs.put(line.getKey(), out.unitCost());
            done.add(out);
        }
        return costs;
    }

    /** Brings units into {@code toId} at the cost they left the source with. */
    void arrive(MerchantContext ctx, Long toId, Map<Long, Long> quantities, Map<Long, BigDecimal> costs,
                Map<Long, String> labels, String reason, String reference, String note, String batchId,
                String sourceType, Long sourceId, List<Applied> done) {
        for (Map.Entry<Long, Long> line : new TreeMap<>(quantities).entrySet()) {
            done.add(apply(ctx, Change.of(toId, line.getKey(), MovementType.TRANSFER_IN, line.getValue(), reason,
                    labels.get(line.getKey())).costed(costs.get(line.getKey()), null).from(sourceType, sourceId),
                    reference, note, batchId).orElseThrow());
        }
    }

    /** An instant transfer: both sides in one transaction, every row locked first in a fixed order. */
    Map<Long, BigDecimal> transferNow(MerchantContext ctx, Long fromId, Long toId, Map<Long, Long> quantities,
                                      Map<Long, String> labels, String reference, String note, String batchId,
                                      String sourceType, Long sourceId, List<Applied> done) {
        List<Long> places = fromId < toId ? List.of(fromId, toId) : List.of(toId, fromId);
        for (Long place : places) {
            new TreeMap<>(quantities).keySet().forEach(variantId -> lockedLevel(ctx, place, variantId));
        }
        Map<Long, BigDecimal> costs = dispatch(ctx, fromId, quantities, labels, reference, note, batchId, sourceType,
                sourceId, done);
        arrive(ctx, toId, quantities, costs, labels, null, reference, note, batchId, sourceType, sourceId, done);
        return costs;
    }

    private Optional<Applied> apply(MerchantContext ctx, Change change, String reference, String note,
                                    String batchId) {
        Long merchantId = ctx.merchantId();
        boolean adding = change.counted() != null ? change.counted() > 0 : change.delta() > 0;
        Optional<StockLevel> found = adding
                ? Optional.of(lockedLevel(ctx, change.locationId(), change.variantId()))
                : levels.findForUpdate(merchantId, change.locationId(), change.variantId());
        long current = found.map(StockLevel::getQuantity).orElse(0L);
        long reserved = found.map(StockLevel::getReservedQuantity).orElse(0L);
        long target = change.counted() != null ? change.counted() : current + change.delta();
        if (target < reserved) {
            throw shortage(change, current, reserved);
        }
        long difference = target - current;
        if (difference == 0) {
            return Optional.empty(); // a count that matches the record changes nothing and writes no history
        }
        StockLevel level = found.orElseThrow(); // a removal only gets here when a row (with enough units) exists
        BigDecimal unit = level.getAvgUnitCost();
        if (difference > 0) {
            unit = incomingCost(change, level);
            level.setAvgUnitCost(current == 0 ? unit : Money.round(level.getAvgUnitCost()
                    .multiply(BigDecimal.valueOf(current)).add(unit.multiply(BigDecimal.valueOf(difference)))
                    .divide(BigDecimal.valueOf(target), Money.SCALE, Money.MODE)));
        }
        level.setQuantity(target);
        StockLevel saved = levels.saveAndFlush(level);
        movements.save(new StockMovement(merchantId, change.locationId(), change.variantId(), change.type(),
                difference, target, change.reason(), reference, note, batchId, ctx.email(), change.sourceType(),
                change.sourceId(), unit, Money.times(unit, difference)));
        return Optional.of(new Applied(saved, difference, unit));
    }

    /** Cost of incoming units: the stated one, else the current average, else the declared catalog cost, else 0. */
    private static BigDecimal incomingCost(Change change, StockLevel level) {
        if (change.unitCost() != null) {
            return Money.round(change.unitCost());
        }
        if (level.getAvgUnitCost().signum() > 0 || change.fallbackCost() == null) {
            return level.getAvgUnitCost();
        }
        return Money.round(change.fallbackCost());
    }

    private static BusinessRuleException shortage(Change change, long onHand, long reserved) {
        if (reserved > 0) {
            return new BusinessRuleException("Cannot take " + change.label() + " below " + reserved
                    + ": that many units are reserved for orders (" + onHand + " on hand)");
        }
        long wanted = change.delta() == null ? 0 : -change.delta();
        return new BusinessRuleException("Not enough stock for " + change.label() + ": " + onHand + " available"
                + (wanted > 0 ? ", " + wanted + " requested" : ""));
    }

    /** The row for this location and variant, created if needed, with a write lock held until the transaction ends. */
    StockLevel lockedLevel(MerchantContext ctx, Long locationId, Long variantId) {
        levels.insertIfAbsent(ctx.merchantId(), locationId, variantId, ctx.email());
        return levels.findForUpdate(ctx.merchantId(), locationId, variantId).orElseThrow();
    }

    /** Promises units to an order: they stay on hand but are no longer available to anyone else. */
    StockLevel reserve(MerchantContext ctx, Long locationId, Long variantId, long quantity, String label) {
        StockLevel level = lockedLevel(ctx, locationId, variantId);
        if (level.getAvailableQuantity() < quantity) {
            throw new BusinessRuleException("Not enough available stock for " + label + ": "
                    + Math.max(level.getAvailableQuantity(), 0) + " available, " + quantity + " requested");
        }
        level.setReservedQuantity(level.getReservedQuantity() + quantity);
        return levels.saveAndFlush(level);
    }

    /** Gives reserved units back (order cancelled or edited). */
    StockLevel release(MerchantContext ctx, Long locationId, Long variantId, long quantity, String label) {
        StockLevel level = levels.findForUpdate(ctx.merchantId(), locationId, variantId)
                .orElseThrow(() -> new BusinessRuleException("Nothing is reserved for " + label));
        if (level.getReservedQuantity() < quantity) {
            throw new BusinessRuleException("Only " + level.getReservedQuantity() + " units of " + label
                    + " are reserved, cannot release " + quantity);
        }
        level.setReservedQuantity(level.getReservedQuantity() - quantity);
        return levels.saveAndFlush(level);
    }
}
