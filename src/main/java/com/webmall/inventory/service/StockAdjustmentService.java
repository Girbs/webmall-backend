package com.webmall.inventory.service;

import com.webmall.catalog.domain.Product;
import com.webmall.catalog.service.ProductLookup;
import com.webmall.inventory.api.CountDtos.CountView;
import com.webmall.inventory.domain.AdjustmentKind;
import com.webmall.inventory.domain.CountStatus;
import com.webmall.inventory.domain.InventorySnapshotLine;
import com.webmall.inventory.domain.ReceptionLine;
import com.webmall.inventory.domain.ReceptionSource;
import com.webmall.inventory.domain.StockAdjustment;
import com.webmall.inventory.domain.StockAdjustmentItem;
import com.webmall.inventory.domain.StockCount;
import com.webmall.inventory.domain.StockCountItem;
import com.webmall.inventory.repository.StockAdjustmentRepository;
import com.webmall.inventory.repository.StockCountRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextHolder;
import com.webmall.shared.security.Permission;
import com.webmall.shared.sequence.DocumentNumbers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * "Balance Stock": turns a finished count into the corrections that make the books match the shelves. A shortage takes
 * the missing units out of the lots the snapshot recorded, oldest first, under the same row locks a sale uses. A surplus
 * creates a new lot (a POSTED reception whose source is ADJUSTMENT) at the weighted average cost of what the snapshot
 * held, or at the cost the counter gave when the product had no stock. Products that were not counted are untouched.
 *
 * The branch cannot move stock while the count is OPEN, so the lots still hold exactly what the snapshot recorded; the
 * lock-and-check below is a safety net that refuses (and writes nothing) if that were ever not true.
 *
 * Balancing is idempotent: the count row is locked, a count that is already BALANCED returns its adjustment, and the
 * database allows only one adjustment per count. Nothing is written unless every correction can be made.
 */
@Service
public class StockAdjustmentService {

    private static final String PREFIX = "ADJ";

    private final StockCountRepository counts;
    private final StockAdjustmentRepository adjustments;
    private final ProductLookup products;
    private final StockLedger ledger;
    private final GeneratedReceptions generated;
    private final DocumentNumbers numbers;
    private final AccessPolicy accessPolicy;

    public StockAdjustmentService(StockCountRepository counts, StockAdjustmentRepository adjustments,
                                  ProductLookup products, StockLedger ledger, GeneratedReceptions generated,
                                  DocumentNumbers numbers, AccessPolicy accessPolicy) {
        this.counts = counts;
        this.adjustments = adjustments;
        this.products = products;
        this.ledger = ledger;
        this.generated = generated;
        this.numbers = numbers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional
    public CountView balance(Long countId) {
        CompanyContext ctx = CompanyContextHolder.require();
        StockCount count = counts.findForUpdate(countId, ctx.companyId())
                .orElseThrow(() -> new NotFoundException("Stock count", countId));
        accessPolicy.requireBranchPermission(Permission.STOCK_ADJUSTMENT_MANAGE, count.getBranchId());
        if (count.getStatus() == CountStatus.BALANCED) {
            return StockCountService.toView(count,
                    adjustments.findByStockCountIdAndCompanyId(count.getId(), ctx.companyId()).orElse(null));
        }
        if (count.getStatus() == CountStatus.CANCELLED) {
            throw new BusinessRuleException("A cancelled count cannot be balanced");
        }
        // products in ascending id order: the same lock order every other stock movement uses
        List<StockCountItem> counted = count.getItems().stream().filter(StockCountItem::isCounted)
                .sorted(Comparator.comparing(StockCountItem::getProductId)).toList();
        if (counted.isEmpty()) {
            throw new BusinessRuleException("Record at least one counted quantity before balancing the stock");
        }
        Map<Long, Product> byId = products.byIds(ctx.companyId(),
                counted.stream().map(StockCountItem::getProductId).toList());
        Map<Long, List<InventorySnapshotLine>> snapshotByProduct = count.getSnapshot().getLines().stream()
                .collect(Collectors.groupingBy(InventorySnapshotLine::getProductId));

        StockAdjustment adjustment = new StockAdjustment();
        adjustment.setCompanyId(ctx.companyId());
        adjustment.setBranchId(count.getBranchId());
        adjustment.setStockCountId(count.getId());
        adjustment.setReference(numbers.next(ctx.companyId(), PREFIX));
        adjustment.setAdjustedAt(Instant.now());

        List<StockAdjustmentItem> surplusItems = new ArrayList<>();
        List<GeneratedReceptions.NewLot> newLots = new ArrayList<>();
        for (StockCountItem item : counted) {
            Product product = byId.get(item.getProductId());
            BigDecimal difference = item.getCountedQuantity().subtract(item.getSystemQuantity());
            List<InventorySnapshotLine> snapshotLines = snapshotByProduct.getOrDefault(item.getProductId(), List.of());
            if (difference.signum() < 0) {
                takeOut(adjustment, count, item, product, difference.negate(), snapshotLines);
            } else if (difference.signum() > 0) {
                if (!"NONE".equals(product.getTracking()))
                    throw new BusinessRuleException("Receive tracked surplus with its lot or serial number on a separate reception.");
                BigDecimal cost = surplusCost(item, product, snapshotLines);
                surplusItems.add(newItem(adjustment, count, item, AdjustmentKind.SURPLUS, difference, cost));
                newLots.add(new GeneratedReceptions.NewLot(item.getProductId(), null, difference, cost, null, null));
            }
        }
        if (!newLots.isEmpty()) {
            List<ReceptionLine> created = generated.post(ctx.companyId(), count.getBranchId(),
                    ReceptionSource.ADJUSTMENT, "Stock count " + count.getReference(), newLots);
            for (int i = 0; i < surplusItems.size(); i++) {
                surplusItems.get(i).setSurplusStockId(created.get(i).getId());
            }
        }
        count.setStatus(CountStatus.BALANCED);
        adjustments.saveAndFlush(adjustment);
        counts.saveAndFlush(count);
        return StockCountService.toView(count, adjustment);
    }

    /**
     * A shortage: drains {@code shortage} units from the lots the snapshot recorded, oldest first, one adjustment item
     * per lot touched. The lots are locked and re-read first. Because the branch is frozen during a count they still
     * hold what the snapshot recorded; if they somehow hold less, the whole balance is refused rather than guessed.
     */
    private void takeOut(StockAdjustment adjustment, StockCount count, StockCountItem item, Product product,
                         BigDecimal shortage, List<InventorySnapshotLine> snapshotLines) {
        Map<Long, InventorySnapshotLine> byLot = snapshotLines.stream()
                .collect(Collectors.toMap(InventorySnapshotLine::getReceptionLineId, Function.identity()));
        BigDecimal remaining = shortage;
        for (LotBalance balance : ledger.lockAndBalance(count.getCompanyId(), count.getBranchId(), item.getProductId())) {
            InventorySnapshotLine recorded = byLot.get(balance.lot().getId());
            if (remaining.signum() == 0) {
                break;
            }
            if (recorded == null || balance.isEmpty()) {
                continue;
            }
            BigDecimal take = balance.onHand().min(remaining);
            StockAdjustmentItem line = newItem(adjustment, count, item, AdjustmentKind.DEFICIT, take,
                    balance.lot().getUnitCost());
            line.setSnapshotLineId(recorded.getId());
            line.setSourceStockId(balance.lot().getId());
            remaining = remaining.subtract(take);
        }
        if (remaining.signum() > 0) {
            throw new BusinessRuleException("The stock of " + product.getSku() + " no longer matches the count snapshot: "
                    + remaining.stripTrailingZeros().toPlainString() + " units cannot be taken out. Cancel this count and start a new one");
        }
    }

    /** Weighted average cost of the snapshot lots; for a product that had none, the cost the counter gave. */
    private static BigDecimal surplusCost(StockCountItem item, Product product, List<InventorySnapshotLine> snapshotLines) {
        if (!snapshotLines.isEmpty()) return averageCost(snapshotLines);
        if (item.getSurplusUnitCost() == null) {
            throw new BusinessRuleException(product.getSku() + " had no stock to take a cost from: give the unit cost of the surplus");
        }
        return Quantities.cost(item.getSurplusUnitCost());
    }

    static BigDecimal averageCost(List<InventorySnapshotLine> snapshotLines) {
        BigDecimal quantity = snapshotLines.stream().map(InventorySnapshotLine::getQuantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal value = snapshotLines.stream().map(l -> l.getQuantity().multiply(l.getUnitCost()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return value.divide(quantity, Quantities.SCALE, RoundingMode.HALF_UP);
    }

    private static StockAdjustmentItem newItem(StockAdjustment adjustment, StockCount count, StockCountItem countItem,
                                               AdjustmentKind kind, BigDecimal quantity, BigDecimal unitCost) {
        StockAdjustmentItem line = new StockAdjustmentItem();
        line.setCompanyId(count.getCompanyId());
        line.setBranchId(count.getBranchId());
        line.setProductId(countItem.getProductId());
        line.setStockCountItemId(countItem.getId());
        line.setKind(kind);
        line.setQuantity(quantity);
        line.setUnitCost(unitCost);
        adjustment.addItem(line);
        return line;
    }
}

