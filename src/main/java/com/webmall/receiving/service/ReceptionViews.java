package com.webmall.receiving.service;

import com.webmall.catalog.api.VariantRef;
import com.webmall.location.api.LocationView;
import com.webmall.receiving.api.Financials;
import com.webmall.receiving.api.LineFinancials;
import com.webmall.receiving.api.ReceptionSummary;
import com.webmall.receiving.api.ReceptionView;
import com.webmall.receiving.domain.ExpenseCategory;
import com.webmall.receiving.domain.Reception;
import com.webmall.receiving.domain.ReceptionLine;
import com.webmall.receiving.domain.ReceptionStatus;
import com.webmall.receiving.domain.Supplier;
import com.webmall.receiving.repository.ReceptionEventRepository;
import com.webmall.receiving.repository.ReceptionPostingRepository;
import com.webmall.receiving.repository.SupplierRepository;
import com.webmall.shared.finance.Money;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import com.webmall.stock.api.StockLookup;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Builds the read models. Costs are business-sensitive: unless the caller holds INVENTORY_COST_VIEW, every price,
 * cost, expense and the whole financial summary is left out, whatever the portal chooses to display.
 */
@Component
class ReceptionViews {

    private final ReceivingSupport support;
    private final SupplierRepository suppliers;
    private final ReceptionPostingRepository postings;
    private final ReceptionEventRepository events;

    ReceptionViews(ReceivingSupport support, SupplierRepository suppliers, ReceptionPostingRepository postings,
                   ReceptionEventRepository events) {
        this.support = support;
        this.suppliers = suppliers;
        this.postings = postings;
        this.events = events;
    }

    /** The financial rules applied to a stored reception (expected quantities, entered prices and expenses). */
    static Financials financials(Reception r) {
        List<ReceptionCalculator.LineInput> lines = r.getLines().stream()
                .map(l -> new ReceptionCalculator.LineInput(l.getVariantId(), l.getExpectedQuantity(),
                        l.getReceivedQuantity(), l.getUnitPrice(), l.getListPrice(), l.getTaxRate()))
                .toList();
        List<ReceptionCalculator.ExpenseInput> expenses = r.getExpenses().stream()
                .map(e -> new ReceptionCalculator.ExpenseInput(e.getAmount(), e.getAllocationMethod())).toList();
        return ReceptionCalculator.calculate(r.getCurrency(), r.isPricesIncludeTax(), r.getCommissionRate(),
                r.getPaymentFeeRate(), lines, expenses, r.getStatus() == ReceptionStatus.RECEIVED);
    }

    private List<ReceptionView.Posting> postingViews(MerchantContext ctx, Reception r, boolean costs) {
        Map<Long, String> skus = r.getLines().stream()
                .collect(Collectors.toMap(ReceptionLine::getId, ReceptionLine::getSku));
        return postings.findByMerchantIdAndReceptionIdOrderByIdAsc(ctx.merchantId(), r.getId()).stream()
                .map(p -> new ReceptionView.Posting(p.getId(), p.getPostedAt(), p.getPostedBy(), p.getNote(),
                        p.getBatchId(), p.getLines().stream().map(pl -> new ReceptionView.PostingLine(pl.getLineId(),
                        skus.get(pl.getLineId()), pl.getReceivedQuantity(), pl.getRejectedQuantity(),
                        costs ? pl.getUnitCost() : null)).toList())).toList();
    }

    private List<ReceptionView.Event> eventViews(MerchantContext ctx, Reception r) {
        return events.findByMerchantIdAndReceptionIdOrderByCreatedAtAscIdAsc(ctx.merchantId(), r.getId()).stream()
                .map(e -> new ReceptionView.Event(e.getEventType(), e.getMessage(), e.getCreatedAt(),
                        e.getCreatedBy())).toList();
    }

    ReceptionView view(MerchantContext ctx, Reception r) {
        boolean costs = ReceivingSupport.canSeeCosts(ctx);
        List<Long> variantIds = r.getLines().stream().map(ReceptionLine::getVariantId).toList();
        Map<Long, VariantRef> refs = support.variants(ctx.merchantId(), variantIds);
        Map<Long, StockLookup.Level> levels = support.levelsAt(ctx.merchantId(), r.getLocationId(), variantIds);
        String supplierName = r.getSupplierId() == null ? null : suppliers
                .findByIdAndMerchantId(r.getSupplierId(), ctx.merchantId()).map(Supplier::getName).orElse(null);
        boolean open = r.getStatus().acceptsGoods();
        Financials financials = financials(r);

        List<ReceptionView.Line> lines = new ArrayList<>();
        for (int i = 0; i < r.getLines().size(); i++) {
            ReceptionLine l = r.getLines().get(i);
            VariantRef ref = refs.get(l.getVariantId());
            StockLookup.Level level = levels.getOrDefault(l.getVariantId(), new StockLookup.Level(0, 0));
            LineFinancials money = financials.lines().get(i);
            lines.add(new ReceptionView.Line(l.getId(), l.getVariantId(), l.getSku(), l.getProductName(),
                    ref == null ? "" : ref.optionLabel(), ref == null ? null : ref.categoryName(),
                    ref == null ? null : ref.subCategoryName(), l.getUnitOfMeasure(), l.getExpectedQuantity(),
                    l.getReceivedQuantity(), l.getRejectedQuantity(), open ? l.pendingQuantity() : 0,
                    level.onHand(), level.reserved(), level.available(), costs ? l.getUnitPrice() : null,
                    costs ? l.getListPrice() : null, costs ? l.getTaxRate() : null,
                    costs ? l.getUnitLandedCost() : null, costs ? money.purchaseValue() : null,
                    costs ? money.allocatedExpenses() : null, costs ? money.revenueBeforeTax() : null,
                    costs ? money.taxCollected() : null, costs ? money.netContribution() : null));
        }
        List<ReceptionView.Expense> expenses = !costs ? List.of() : r.getExpenses().stream()
                .map(e -> new ReceptionView.Expense(e.getId(), e.getCategory(), e.getDescription(), e.getAmount(),
                        e.getAllocationMethod())).toList();
        Map<ExpenseCategory, BigDecimal> perKind = new EnumMap<>(ExpenseCategory.class);
        if (costs) {
            r.getExpenses().forEach(e -> perKind.merge(e.getCategory(), Money.round(e.getAmount()), BigDecimal::add));
        }
        List<ReceptionView.ExpenseTotal> expenseTotals = perKind.entrySet().stream()
                .map(e -> new ReceptionView.ExpenseTotal(e.getKey(), e.getValue())).toList();
        List<ReceptionView.Document> documents = r.getDocuments().stream().map(d -> new ReceptionView.Document(
                d.getId(), d.getLabel(), d.getUrl(), d.getCreatedAt(), d.getCreatedBy())).toList();
        long expected = r.getLines().stream().mapToLong(ReceptionLine::getExpectedQuantity).sum();
        long received = r.getLines().stream().mapToLong(ReceptionLine::getReceivedQuantity).sum();
        long rejected = r.getLines().stream().mapToLong(ReceptionLine::getRejectedQuantity).sum();
        LocationView place = support.allLocations(ctx.merchantId()).get(r.getLocationId());
        boolean editable = !r.hasPostings() && (r.getStatus() == ReceptionStatus.DRAFT
                || r.getStatus() == ReceptionStatus.PENDING) && ctx.can(Permission.RECEPTION_MANAGE);
        return new ReceptionView(r.getId(), r.getReference(), r.getStatus().name(), r.getSupplierId(), supplierName,
                r.getPurchaseOrderRef(), r.getLocationId(), place == null ? null : place.name(),
                place == null || place.type() == null ? null : place.type().name(), r.getReceptionDate(),
                r.getCurrency(), r.isPricesIncludeTax(), costs ? r.getCommissionRate() : null,
                costs ? r.getPaymentFeeRate() : null, r.getNotes(), r.isClosedShort(), editable, r.getReceivedBy(),
                r.getFirstPostedAt(), r.getLastPostedAt(), r.getCancelledAt(), r.getCancelledBy(),
                r.getCancelReason(), expected, received, rejected, open ? expected - received - rejected : 0, costs,
                r.getStatus().showsInInventory(), lines, expenses, expenseTotals, documents,
                postingViews(ctx, r, costs), eventViews(ctx, r), costs ? financials : null, r.getCreatedAt(),
                r.getCreatedBy(), r.getUpdatedAt(), r.getVersion());
    }

    List<ReceptionSummary> summaries(MerchantContext ctx, List<Reception> rows) {
        boolean costs = ReceivingSupport.canSeeCosts(ctx);
        Map<Long, LocationView> places = support.allLocations(ctx.merchantId());
        Collection<Long> supplierIds = rows.stream().map(Reception::getSupplierId).filter(Objects::nonNull)
                .distinct().toList();
        Map<Long, String> names = new HashMap<>();
        if (!supplierIds.isEmpty()) {
            suppliers.findByMerchantIdAndIdIn(ctx.merchantId(), supplierIds)
                    .forEach(s -> names.put(s.getId(), s.getName()));
        }
        return rows.stream().map(r -> {
            long expected = r.getLines().stream().mapToLong(ReceptionLine::getExpectedQuantity).sum();
            long received = r.getLines().stream().mapToLong(ReceptionLine::getReceivedQuantity).sum();
            long rejected = r.getLines().stream().mapToLong(ReceptionLine::getRejectedQuantity).sum();
            LocationView place = places.get(r.getLocationId());
            Financials f = costs ? financials(r) : null;
            return new ReceptionSummary(r.getId(), r.getReference(), r.getStatus().name(), r.getSupplierId(),
                    names.get(r.getSupplierId()), r.getPurchaseOrderRef(), r.getLocationId(),
                    place == null ? null : place.name(), r.getReceptionDate(), r.getLines().size(), expected,
                    received, rejected, r.getStatus().acceptsGoods() ? expected - received - rejected : 0,
                    r.getCurrency(), f == null ? null : Money.round(f.landedTotal()),
                    f == null || !f.projectionComplete() ? null : f.grossProfit(),
                    f == null ? null : f.marginPercent(), f == null ? null : f.roiPercent(),
                    f != null && f.projectionComplete(), r.getCreatedAt(), r.getCreatedBy());
        }).toList();
    }
}
