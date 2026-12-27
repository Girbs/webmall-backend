package com.webmall.inventory.service;

import com.webmall.catalog.domain.Product;
import com.webmall.catalog.service.ProductLookup;
import com.webmall.company.api.CompanyLookup;
import com.webmall.company.api.CompanyView;
import com.webmall.company.api.SaleAmounts;
import com.webmall.inventory.api.InventoryDtos.InventorySummary;
import com.webmall.inventory.api.InventoryDtos.LotView;
import com.webmall.inventory.api.InventoryDtos.StockView;
import com.webmall.inventory.domain.ReceptionLine;
import com.webmall.shared.exception.ForbiddenException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.BranchScope;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextHolder;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read models of the calculated stock. Both views come from the same {@link StockLedger} balances: the lot view lists
 * them as they are, the consolidated view only adds them up per branch and product. A person sees only the branches
 * where their role holds INVENTORY_VIEW.
 */
@Service
public class InventoryService {

    private final StockLedger ledger;
    private final CompanyLookup companies;
    private final ProductLookup products;
    private final AccessPolicy accessPolicy;

    public InventoryService(StockLedger ledger, ProductLookup products, AccessPolicy accessPolicy, CompanyLookup companies) {
        this.companies = companies;
        this.ledger = ledger;
        this.products = products;
        this.accessPolicy = accessPolicy;
    }

    /** Lots with stock left (or all posted lots with {@code includeEmpty}), oldest first, optionally of one branch. */
    @Transactional(readOnly = true)
    public List<LotView> lots(Long branchId, boolean includeEmpty) {
        CompanyContext ctx = CompanyContextHolder.require();
        CompanyView company = companies.getView(ctx.companyId());
        var lots = balances(ctx, branchId).stream().filter(b -> includeEmpty || !b.isEmpty()).toList();
        var reserved = ledger.reservedByLot(ctx.companyId(), lots);
        var catalog = products.byIds(ctx.companyId(), lots.stream().map(b -> b.lot().getProductId()).distinct().toList());
        return lots.stream()
                .map(b -> toLotView(b, company, catalog.get(b.lot().getProductId()),
                        reserved.getOrDefault(b.lot().getId(), BigDecimal.ZERO)))
                .toList();
    }

    /** Legacy onHand is available stock. Physical stock includes unshipped reservations even on depleted lots. */
    @Transactional(readOnly = true)
    public List<StockView> stock(Long branchId, boolean includeEmpty) {
        CompanyContext ctx = CompanyContextHolder.require();
        CompanyView company = companies.getView(ctx.companyId());
        List<LotBalance> balances = balances(ctx, branchId);
        Map<Long, BigDecimal> reserved = ledger.reservedByLot(ctx.companyId(), balances);
        Set<Long> productIds = new HashSet<>();
        balances.forEach(b -> productIds.add(b.lot().getProductId()));
        Map<Long, Product> byId = products.byIds(ctx.companyId(), productIds);

        record Position(Long branchId, Long productId) {}
        var groups = balances.stream().collect(java.util.stream.Collectors.groupingBy(
                b -> new Position(b.lot().getBranchId(), b.lot().getProductId())));
        return groups.entrySet().stream()
                .map(entry -> {
                    Product product = byId.get(entry.getKey().productId());
                    BigDecimal available = BigDecimal.ZERO, cost = BigDecimal.ZERO;
                    BigDecimal pending = BigDecimal.ZERO, pendingCost = BigDecimal.ZERO;
                    for (LotBalance balance : entry.getValue()) {
                        ReceptionLine lot = balance.lot();
                        BigDecimal held = reserved.getOrDefault(lot.getId(), BigDecimal.ZERO);
                        available = available.add(balance.onHand());
                        cost = cost.add(balance.value());
                        pending = pending.add(held);
                        pendingCost = pendingCost.add(held.multiply(lot.getUnitCost()));
                    }
                    return new StockView(entry.getKey().branchId(), product.getId(), product.getSku(), product.getName(),
                            available, cost, product.getUnit().name(), pending, available.add(pending), cost.add(pendingCost),
                            SaleAmounts.of(available.multiply(product.getSalePrice()), company).net(),product.getParentId());
                })
                .filter(row -> includeEmpty || row.onHand().signum() > 0)
                .sorted(Comparator.comparing(StockView::branchId).thenComparing(StockView::productName,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<InventorySummary> summary(Long branchId) {
        var groups = stock(branchId, true).stream().collect(java.util.stream.Collectors.groupingBy(StockView::branchId));
        return groups.entrySet().stream().map(entry -> {
            List<StockView> rows = entry.getValue();
            return new InventorySummary(entry.getKey(), rows.size(),
                    rows.stream().filter(r -> r.onHand().signum() == 0).count(),
                    rows.stream().map(StockView::physicalValue).reduce(BigDecimal.ZERO, BigDecimal::add),
                    rows.stream().map(StockView::value).reduce(BigDecimal.ZERO, BigDecimal::add),
                    rows.stream().map(StockView::expectedRevenue).reduce(BigDecimal.ZERO, BigDecimal::add));
        }).sorted(Comparator.comparing(InventorySummary::branchId)).toList();
    }

    private List<LotBalance> balances(CompanyContext ctx, Long branchId) {
        BranchScope scope = accessPolicy.branchScope(Permission.INVENTORY_VIEW);
        if (branchId != null) {
            if (!scope.contains(branchId)) {
                throw new ForbiddenException("You do not have the permission " + Permission.INVENTORY_VIEW + " in this branch");
            }
            return ledger.postedLots(ctx.companyId(), Set.of(branchId));
        }
        return ledger.postedLots(ctx.companyId(), scope.all() ? null : scope.branchIds());
    }

    private static LotView toLotView(LotBalance b, CompanyView company, Product product, BigDecimal reserved) {
        ReceptionLine lot = b.lot();
        return new LotView(lot.getId(), lot.getReception().getId(), lot.getReception().getReference(), lot.getBranchId(),
                lot.getProductId(), lot.getSupplierId(), lot.getLotCode(), lot.getExpiryDate(), lot.getUnitCost(),
                lot.getQuantityReceived(), b.onHand(), lot.getReception().getReceivedAt(), lot.getReception().getSourceType(),
                product.getSku(), product.getName(), product.getUnit().name(), product.getSalePrice(), reserved,
                b.orders().subtract(reserved), b.transferred(), b.deficit(), b.physicalOnHand(reserved),
                SaleAmounts.of(b.onHand().multiply(product.getSalePrice()), company).net(),product.getParentId());
    }
}
