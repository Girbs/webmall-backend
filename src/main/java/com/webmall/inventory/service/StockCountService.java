package com.webmall.inventory.service;

import com.webmall.branch.api.BranchLookup;
import com.webmall.catalog.domain.Product;
import com.webmall.catalog.service.ProductLookup;
import com.webmall.inventory.api.CountDtos.AdjustmentItemView;
import com.webmall.inventory.api.CountDtos.AdjustmentView;
import com.webmall.inventory.api.CountDtos.CountItemView;
import com.webmall.inventory.api.CountDtos.CountView;
import com.webmall.inventory.api.CountDtos.CountedItemRequest;
import com.webmall.inventory.api.CountDtos.RecordCountRequest;
import com.webmall.inventory.api.CountDtos.StartCountRequest;
import com.webmall.inventory.domain.CountStatus;
import com.webmall.inventory.domain.InventorySnapshot;
import com.webmall.inventory.domain.InventorySnapshotLine;
import com.webmall.inventory.domain.ReceptionLine;
import com.webmall.inventory.domain.StockAdjustment;
import com.webmall.inventory.domain.StockCount;
import com.webmall.inventory.domain.StockCountItem;
import com.webmall.inventory.repository.StockAdjustmentRepository;
import com.webmall.inventory.repository.StockCountRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.ForbiddenException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.BranchScope;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextHolder;
import com.webmall.shared.security.Permission;
import com.webmall.shared.sequence.DocumentNumbers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Counting the shelves of one branch. Starting a count takes the branch's exclusive lock, so it waits for the stock
 * movements in flight, then records what the branch holds, lot by lot, in an immutable snapshot. While the count is
 * OPEN no stock can move in the branch (see {@link BranchStockGuard}), which keeps the snapshot equal to the real stock
 * until the count is balanced or cancelled. People then record what they found, per product; products that are not
 * recorded are left alone. Posting the corrections is {@link StockAdjustmentService}.
 */
@Service
public class StockCountService {

    private static final String PREFIX = "CNT";

    private final StockCountRepository counts;
    private final StockAdjustmentRepository adjustments;
    private final ProductLookup products;
    private final BranchLookup branchLookup;
    private final StockLedger ledger;
    private final DocumentNumbers numbers;
    private final AccessPolicy accessPolicy;

    public StockCountService(StockCountRepository counts, StockAdjustmentRepository adjustments, ProductLookup products,
                             BranchLookup branchLookup, StockLedger ledger, DocumentNumbers numbers,
                             AccessPolicy accessPolicy) {
        this.counts = counts;
        this.adjustments = adjustments;
        this.products = products;
        this.branchLookup = branchLookup;
        this.ledger = ledger;
        this.numbers = numbers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<CountView> list() {
        CompanyContext ctx = CompanyContextHolder.require();
        BranchScope scope = accessPolicy.branchScope(Permission.STOCK_COUNT_VIEW);
        List<StockCount> found = scope.all()
                ? counts.findByCompanyIdOrderByIdDesc(ctx.companyId())
                : counts.findByCompanyIdAndBranchIdInOrderByIdDesc(ctx.companyId(), scope.branchIds());
        return found.stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public CountView get(Long id) {
        CompanyContext ctx = CompanyContextHolder.require();
        StockCount count = counts.findByIdAndCompanyId(id, ctx.companyId())
                .orElseThrow(() -> new NotFoundException("Stock count", id));
        if (!accessPolicy.branchScope(Permission.STOCK_COUNT_VIEW).contains(count.getBranchId())) {
            throw new ForbiddenException("You do not work in the branch of this count");
        }
        return view(count);
    }

    /**
     * Opens a count and freezes the branch's stock movements. Only one count can be open per branch. Products with
     * stock on hand get a count item holding what the snapshot says (the "system quantity").
     */
    @Transactional
    public CountView start(StartCountRequest request) {
        CompanyContext ctx = accessPolicy.requireBranchPermission(Permission.STOCK_COUNT_MANAGE, request.branchId());
        if (branchLookup.activeBranchIds(ctx.companyId(), Set.of(request.branchId())).isEmpty()) {
            throw new BusinessRuleException("The branch must exist and be active");
        }
        branchLookup.lockForStockCount(ctx.companyId(), request.branchId());
        if (counts.existsByCompanyIdAndBranchIdAndStatus(ctx.companyId(), request.branchId(), CountStatus.OPEN)) {
            throw new BusinessRuleException("A count is already open in this branch: balance or cancel it first");
        }

        InventorySnapshot snapshot = new InventorySnapshot();
        snapshot.setCompanyId(ctx.companyId());
        snapshot.setBranchId(request.branchId());
        snapshot.setTakenAt(Instant.now());
        Map<Long, BigDecimal> systemByProduct = new TreeMap<>();
        for (LotBalance balance : ledger.postedLots(ctx.companyId(), Set.of(request.branchId()))) {
            if (balance.isEmpty()) {
                continue;
            }
            ReceptionLine lot = balance.lot();
            InventorySnapshotLine line = new InventorySnapshotLine();
            line.setCompanyId(ctx.companyId());
            line.setBranchId(request.branchId());
            line.setProductId(lot.getProductId());
            line.setReceptionLineId(lot.getId());
            line.setQuantity(balance.onHand());
            line.setUnitCost(lot.getUnitCost());
            snapshot.addLine(line);
            systemByProduct.merge(lot.getProductId(), balance.onHand(), BigDecimal::add);
        }

        StockCount count = new StockCount();
        count.setCompanyId(ctx.companyId());
        count.setBranchId(request.branchId());
        count.setSnapshot(snapshot);
        count.setReference(numbers.next(ctx.companyId(), PREFIX));
        count.setNotes(request.notes() == null || request.notes().isBlank() ? null : request.notes().trim());
        systemByProduct.forEach((productId, quantity) -> count.addItem(newItem(count, productId, quantity)));
        return view(counts.saveAndFlush(count));
    }

    /**
     * Records what was found. Saying a product's quantity again replaces the earlier figure. A product that had no
     * stock in the snapshot can be added: it is a surplus, and may carry the unit cost to give the new lot.
     */
    @Transactional
    public CountView record(Long id, RecordCountRequest request) {
        StockCount count = lock(id);
        CompanyContext ctx = accessPolicy.requireBranchPermission(Permission.STOCK_COUNT_MANAGE, count.getBranchId());
        requireOpen(count);
        Map<Long, Product> byId = products.byIds(ctx.companyId(),
                request.items().stream().map(CountedItemRequest::productId).toList());
        Map<Long, StockCountItem> existing = count.getItems().stream()
                .collect(Collectors.toMap(StockCountItem::getProductId, Function.identity()));
        Set<Long> seen = new HashSet<>();
        for (CountedItemRequest requested : request.items()) {
            if (!seen.add(requested.productId())) {
                throw new BusinessRuleException("Product " + requested.productId() + " appears twice in the same count");
            }
            Product product = byId.get(requested.productId());
            if (product == null) {
                throw new NotFoundException("Product", requested.productId());
            }
            StockCountItem item = existing.get(product.getId());
            if (item == null) {
                if (!product.isActive()) {
                    throw new BusinessRuleException("Product " + product.getSku() + " is inactive");
                }
                item = newItem(count, product.getId(), BigDecimal.ZERO);
                count.addItem(item);
                existing.put(product.getId(), item);
            }
            item.setCountedQuantity(Quantities.counted(product, requested.countedQuantity()));
            item.setSurplusUnitCost(requested.surplusUnitCost() == null ? null : Quantities.cost(requested.surplusUnitCost()));
        }
        return view(counts.saveAndFlush(count));
    }


    /** Abandons an open count: nothing about the stock changes, and the branch can move stock again. */
    @Transactional
    public CountView cancel(Long id) {
        StockCount count = lock(id);
        accessPolicy.requireBranchPermission(Permission.STOCK_COUNT_MANAGE, count.getBranchId());
        if (count.getStatus() == CountStatus.CANCELLED) {
            return view(count);
        }
        if (count.getStatus() == CountStatus.BALANCED) {
            throw new BusinessRuleException("A balanced count is final and cannot be cancelled");
        }
        count.setStatus(CountStatus.CANCELLED);
        return view(counts.saveAndFlush(count));
    }

    private StockCountItem newItem(StockCount count, Long productId, BigDecimal systemQuantity) {
        StockCountItem item = new StockCountItem();
        item.setCompanyId(count.getCompanyId());
        item.setBranchId(count.getBranchId());
        item.setProductId(productId);
        item.setSystemQuantity(systemQuantity.setScale(Quantities.SCALE, java.math.RoundingMode.HALF_UP));
        return item;
    }

    private StockCount lock(Long id) {
        CompanyContext ctx = CompanyContextHolder.require();
        return counts.findForUpdate(id, ctx.companyId()).orElseThrow(() -> new NotFoundException("Stock count", id));
    }

    private static void requireOpen(StockCount count) {
        if (!count.isOpen()) {
            throw new BusinessRuleException("This count is " + count.getStatus() + ": it can no longer be changed");
        }
    }

    private CountView view(StockCount count) {
        StockAdjustment adjustment = count.getStatus() == CountStatus.BALANCED
                ? adjustments.findByStockCountIdAndCompanyId(count.getId(), count.getCompanyId()).orElse(null)
                : null;
        return toView(count, adjustment);
    }

    static CountView toView(StockCount c, StockAdjustment adjustment) {
        List<CountItemView> items = c.getItems().stream()
                .map(i -> new CountItemView(i.getId(), i.getProductId(), i.getSystemQuantity(), i.getCountedQuantity(),
                        i.isCounted() ? i.getCountedQuantity().subtract(i.getSystemQuantity()) : null,
                        i.getSurplusUnitCost()))
                .toList();
        AdjustmentView adjustmentView = adjustment == null ? null : new AdjustmentView(adjustment.getId(),
                adjustment.getReference(), adjustment.getBranchId(), adjustment.getStockCountId(),
                adjustment.getAdjustedAt(),
                adjustment.getItems().stream()
                        .map(i -> new AdjustmentItemView(i.getId(), i.getProductId(), i.getKind(), i.getQuantity(),
                                i.getUnitCost(), i.getSourceStockId(), i.getSurplusStockId()))
                        .toList());
        return new CountView(c.getId(), c.getReference(), c.getBranchId(), c.getStatus(), c.getNotes(),
                c.getSnapshot().getTakenAt(), items, adjustmentView, c.getUpdatedAt(), c.getVersion());
    }
}

