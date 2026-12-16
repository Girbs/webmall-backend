package com.webmall.stock.service;

import com.webmall.catalog.api.VariantRef;
import com.webmall.location.api.LocationView;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.MerchantContextHolder;
import com.webmall.shared.security.Permission;
import com.webmall.stock.api.AdjustStockRequest;
import com.webmall.stock.api.CountStockRequest;
import com.webmall.stock.api.GoodsReceiptCommand;
import com.webmall.stock.api.ReorderLevelRequest;
import com.webmall.stock.api.StockGateway;
import com.webmall.stock.api.StockLineRequest;
import com.webmall.stock.api.StockOperationResult;
import com.webmall.stock.api.StockView;
import com.webmall.stock.domain.AdjustmentReason;
import com.webmall.stock.domain.MovementType;
import com.webmall.stock.domain.ReservationStatus;
import com.webmall.stock.domain.StockLevel;
import com.webmall.stock.domain.StockReservation;
import com.webmall.stock.repository.StockLevelRepository;
import com.webmall.stock.repository.StockReservationRepository;
import com.webmall.stock.service.StockOperations.Applied;
import com.webmall.stock.service.StockOperations.Change;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Stock changes requested by users or by other modules. Every method is one transaction: all lines succeed or none
 * does. The role check, the location scope check and the business rules live here; the arithmetic (quantity,
 * average cost, reservations) lives in StockOperations.
 */
@Service
public class StockService implements StockGateway {

    private final StockOperations operations;
    private final StockSupport support;
    private final StockLevelRepository levels;
    private final StockReservationRepository reservations;
    private final AccessPolicy accessPolicy;

    public StockService(StockOperations operations, StockSupport support, StockLevelRepository levels,
                        StockReservationRepository reservations, AccessPolicy accessPolicy) {
        this.operations = operations;
        this.support = support;
        this.levels = levels;
        this.reservations = reservations;
        this.accessPolicy = accessPolicy;
    }

    /**
     * Posts goods that physically arrived (called by the receiving module). Each line raises the location's weighted
     * average cost; a line without a unit cost enters at the current average, or at the variant's declared cost when
     * the location has no stock history yet. Must run in the caller's transaction or its own.
     */
    @Override
    @Transactional
    public StockOperationResult postGoodsReceipt(GoodsReceiptCommand command) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_ADJUST);
        LocationView location = support.writable(ctx, command.locationId());
        if (command.lines().isEmpty()) {
            throw new BusinessRuleException("There is nothing to receive");
        }
        List<Long> ids = command.lines().stream().map(GoodsReceiptCommand.Line::variantId).distinct().toList();
        Map<Long, VariantRef> refs = support.requireVariants(ctx.merchantId(), ids);
        refs.values().forEach(StockSupport::requireReceivable);
        Map<Long, BigDecimal> declared = support.declaredCosts(ctx.merchantId(), ids);

        List<Change> changes = new ArrayList<>();
        for (GoodsReceiptCommand.Line line : command.lines()) {
            if (line.quantity() < 1) {
                throw new BusinessRuleException("Received quantities must be at least 1");
            }
            changes.add(Change.of(location.id(), line.variantId(), MovementType.RECEIPT, line.quantity(), null,
                    refs.get(line.variantId()).sku())
                    .costed(line.unitCost(), declared.get(line.variantId()))
                    .from(command.sourceType(), command.sourceId()));
        }
        String batchId = command.batchId() == null ? UUID.randomUUID().toString() : command.batchId();
        return result(ctx, batchId, operations.applyAll(ctx, changes, StockSupport.clean(command.reference()),
                StockSupport.clean(command.note()), batchId), location);
    }

    @Transactional
    public StockOperationResult adjust(AdjustStockRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_ADJUST);
        LocationView location = support.writable(ctx, request.locationId());
        if (request.quantityChange() == 0) {
            throw new BusinessRuleException("An adjustment must add or remove at least one unit");
        }
        String note = StockSupport.clean(request.note());
        if (request.reason() == AdjustmentReason.OTHER && note == null) {
            throw new BusinessRuleException("Please explain the adjustment in the note when the reason is 'Other'");
        }
        Map<Long, VariantRef> refs = support.requireVariants(ctx.merchantId(), List.of(request.variantId()));
        Map<Long, BigDecimal> declared = support.declaredCosts(ctx.merchantId(), List.of(request.variantId()));
        List<Change> changes = List.of(Change.of(location.id(), request.variantId(), MovementType.ADJUSTMENT,
                request.quantityChange(), request.reason().name(), refs.get(request.variantId()).sku())
                .costed(null, declared.get(request.variantId())).from("ADJUSTMENT", null));
        String batchId = UUID.randomUUID().toString();
        return result(ctx, batchId, operations.applyAll(ctx, changes, null, note, batchId), location);
    }

    @Transactional
    public StockOperationResult count(CountStockRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_COUNT);
        LocationView location = support.writable(ctx, request.locationId());
        Map<Long, Long> counted = new LinkedHashMap<>();
        for (CountStockRequest.CountLine line : request.lines()) {
            if (counted.put(line.variantId(), line.countedQuantity()) != null) {
                throw new BusinessRuleException("The same item is counted twice in this stock count");
            }
        }
        Map<Long, VariantRef> refs = support.requireVariants(ctx.merchantId(), counted.keySet());
        Map<Long, BigDecimal> declared = support.declaredCosts(ctx.merchantId(), counted.keySet());
        List<Change> changes = new ArrayList<>();
        counted.forEach((variantId, quantity) -> changes.add(
                Change.count(location.id(), variantId, quantity, refs.get(variantId).sku())
                        .costed(null, declared.get(variantId)).from("COUNT", null)));
        String batchId = UUID.randomUUID().toString();
        return result(ctx, batchId, operations.applyAll(ctx, changes, null, StockSupport.clean(request.note()),
                batchId), location);
    }

    @Transactional
    public StockView setReorderLevel(Long locationId, Long variantId, ReorderLevelRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_COUNT);
        LocationView location = support.writable(ctx, locationId);
        support.requireVariants(ctx.merchantId(), List.of(variantId));
        StockLevel level = levels.findForUpdate(ctx.merchantId(), locationId, variantId)
                .orElseGet(() -> new StockLevel(ctx.merchantId(), locationId, variantId));
        level.setReorderLevel(request.reorderLevel());
        StockLevel saved = levels.saveAndFlush(level);
        return support.views(ctx, List.of(saved), Map.of(location.id(), location)).get(0);
    }

    private StockOperationResult result(MerchantContext ctx, String batchId, List<Applied> applied,
                                        LocationView... places) {
        Map<Long, LocationView> known = new LinkedHashMap<>();
        for (LocationView place : places) {
            known.put(place.id(), place);
        }
        List<StockLevel> changed = applied.stream().map(Applied::level).collect(Collectors.toList());
        return new StockOperationResult(batchId, support.views(ctx, changed, known));
    }

    // ---- Used by the orders / POS modules (no controller: they call these after their own permission checks) --------

    /** Promises units to an order. They stay on hand but stop being available. All lines or none. */
    @Override
    @Transactional
    public void reserve(Long locationId, String sourceType, Long sourceId, List<StockLineRequest> lines) {
        MerchantContext ctx = MerchantContextHolder.require();
        support.writable(ctx, locationId);
        Map<Long, Long> quantities = StockSupport.mergeLines(lines);
        Map<Long, VariantRef> refs = support.requireVariants(ctx.merchantId(), quantities.keySet());
        for (Map.Entry<Long, Long> line : new TreeMap<>(quantities).entrySet()) {
            operations.reserve(ctx, locationId, line.getKey(), line.getValue(), refs.get(line.getKey()).sku());
            reservations.save(new StockReservation(ctx.merchantId(), locationId, line.getKey(), line.getValue(),
                    sourceType, sourceId));
        }
    }

    /** Gives back everything still reserved for the order (cancelled or edited). */
    @Override
    @Transactional
    public void releaseReservation(String sourceType, Long sourceId) {
        MerchantContext ctx = MerchantContextHolder.require();
        for (StockReservation r : activeReservations(ctx, sourceType, sourceId)) {
            operations.release(ctx, r.getLocationId(), r.getVariantId(), r.getQuantity(), label(r));
            r.setStatus(ReservationStatus.RELEASED);
        }
    }

    /** The order was fulfilled: reserved units leave stock as SALE movements at the average cost. */
    @Override
    @Transactional
    public void fulfilReservation(String sourceType, Long sourceId, String reference) {
        MerchantContext ctx = MerchantContextHolder.require();
        String batchId = UUID.randomUUID().toString();
        for (StockReservation r : activeReservations(ctx, sourceType, sourceId)) {
            operations.release(ctx, r.getLocationId(), r.getVariantId(), r.getQuantity(), label(r));
            operations.applyAll(ctx, List.of(Change.of(r.getLocationId(), r.getVariantId(), MovementType.SALE,
                    -r.getQuantity(), null, label(r)).from(sourceType, sourceId)),
                    StockSupport.clean(reference), null, batchId);
            r.setStatus(ReservationStatus.FULFILLED);
        }
    }

    /** A sale with no prior reservation (point of sale): only available units can be sold. */
    @Override
    @Transactional
    public void sell(Long locationId, String sourceType, Long sourceId, String reference, List<StockLineRequest> lines) {
        MerchantContext ctx = MerchantContextHolder.require();
        support.writable(ctx, locationId);
        Map<Long, Long> quantities = StockSupport.mergeLines(lines);
        Map<Long, VariantRef> refs = support.requireVariants(ctx.merchantId(), quantities.keySet());
        List<Change> changes = new ArrayList<>();
        quantities.forEach((variantId, quantity) -> changes.add(Change.of(locationId, variantId, MovementType.SALE,
                -quantity, null, refs.get(variantId).sku()).from(sourceType, sourceId)));
        operations.applyAll(ctx, changes, StockSupport.clean(reference), null, UUID.randomUUID().toString());
    }

    /** Units come back from a customer and go back on the shelf at the current average cost. */
    @Override
    @Transactional
    public void returnToStock(Long locationId, String sourceType, Long sourceId, String reference,
                              List<StockLineRequest> lines) {
        MerchantContext ctx = MerchantContextHolder.require();
        support.writable(ctx, locationId);
        Map<Long, Long> quantities = StockSupport.mergeLines(lines);
        Map<Long, VariantRef> refs = support.requireVariants(ctx.merchantId(), quantities.keySet());
        Map<Long, BigDecimal> declared = support.declaredCosts(ctx.merchantId(), quantities.keySet());
        List<Change> changes = new ArrayList<>();
        quantities.forEach((variantId, quantity) -> changes.add(Change.of(locationId, variantId, MovementType.RETURN,
                quantity, null, refs.get(variantId).sku()).costed(null, declared.get(variantId))
                .from(sourceType, sourceId)));
        operations.applyAll(ctx, changes, StockSupport.clean(reference), null, UUID.randomUUID().toString());
    }

    private List<StockReservation> activeReservations(MerchantContext ctx, String sourceType, Long sourceId) {
        return reservations.findByMerchantIdAndSourceTypeAndSourceIdAndStatus(ctx.merchantId(), sourceType, sourceId,
                ReservationStatus.ACTIVE);
    }

    private static String label(StockReservation r) {
        return "variant " + r.getVariantId();
    }
}
