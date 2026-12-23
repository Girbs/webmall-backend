package com.webmall.inventory.service;

import com.webmall.catalog.domain.Product;
import com.webmall.catalog.service.ProductLookup;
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
import java.util.LinkedHashMap;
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
    private final ProductLookup products;
    private final AccessPolicy accessPolicy;

    public InventoryService(StockLedger ledger, ProductLookup products, AccessPolicy accessPolicy) {
        this.ledger = ledger;
        this.products = products;
        this.accessPolicy = accessPolicy;
    }

    /** Lots with stock left (or all posted lots with {@code includeEmpty}), oldest first, optionally of one branch. */
    @Transactional(readOnly = true)
    public List<LotView> lots(Long branchId, boolean includeEmpty) {
        CompanyContext ctx = CompanyContextHolder.require();
        return balances(ctx, branchId).stream()
                .filter(b -> includeEmpty || !b.isEmpty())
                .map(b -> toLotView(b))
                .toList();
    }

    /** Stock on hand per branch and product, summed over the lots; products with nothing left are omitted. */
    @Transactional(readOnly = true)
    public List<StockView> stock(Long branchId) {
        CompanyContext ctx = CompanyContextHolder.require();
        List<LotBalance> balances = balances(ctx, branchId).stream().filter(b -> !b.isEmpty()).toList();
        Set<Long> productIds = new HashSet<>();
        balances.forEach(b -> productIds.add(b.lot().getProductId()));
        Map<Long, Product> byId = products.byIds(ctx.companyId(), productIds);

        Map<String, BigDecimal[]> sums = new LinkedHashMap<>();
        Map<String, ReceptionLine> sample = new LinkedHashMap<>();
        for (LotBalance b : balances) {
            ReceptionLine lot = b.lot();
            String key = lot.getBranchId() + ":" + lot.getProductId();
            BigDecimal[] total = sums.computeIfAbsent(key, k -> new BigDecimal[] {BigDecimal.ZERO, BigDecimal.ZERO});
            total[0] = total[0].add(b.onHand());
            total[1] = total[1].add(b.value());
            sample.putIfAbsent(key, lot);
        }
        return sums.entrySet().stream()
                .map(e -> {
                    ReceptionLine lot = sample.get(e.getKey());
                    Product product = byId.get(lot.getProductId());
                    return new StockView(lot.getBranchId(), lot.getProductId(),
                            product == null ? null : product.getSku(), product == null ? null : product.getName(),
                            e.getValue()[0], e.getValue()[1]);
                })
                .sorted(Comparator.comparing(StockView::branchId).thenComparing(StockView::productName,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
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

    private static LotView toLotView(LotBalance b) {
        ReceptionLine lot = b.lot();
        return new LotView(lot.getId(), lot.getReception().getId(), lot.getReception().getReference(), lot.getBranchId(),
                lot.getProductId(), lot.getSupplierId(), lot.getLotCode(), lot.getExpiryDate(), lot.getUnitCost(),
                lot.getQuantityReceived(), b.onHand(), lot.getReception().getReceivedAt());
    }
}
