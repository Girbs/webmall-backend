package com.webmall.stock.service;

import com.webmall.catalog.api.CatalogLookup;
import com.webmall.catalog.api.VariantRef;
import com.webmall.location.api.LocationView;
import com.webmall.merchant.api.MerchantLookup;
import com.webmall.shared.api.PageView;
import com.webmall.shared.finance.Money;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import com.webmall.stock.api.IncomingStockLookup;
import com.webmall.stock.api.MovementView;
import com.webmall.stock.api.StockOverviewView;
import com.webmall.stock.api.StockView;
import com.webmall.stock.api.ValuationView;
import com.webmall.stock.domain.MovementType;
import com.webmall.stock.domain.StockLevel;
import com.webmall.stock.domain.StockMovement;
import com.webmall.stock.repository.StockLevelRepository;
import com.webmall.stock.repository.StockMovementRepository;
import com.webmall.stock.repository.StockTransferRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Read side of the stock module. Callers only ever see the locations they are allowed to work in. */
@Service
@Transactional(readOnly = true)
public class StockQueryService {

    /** Statuses the filters understand; anything else means "all". INCOMING = something is still expected. */
    private static final Set<String> STATUSES = Set.of("ALL", "OUT", "LOW", "IN", "ATTENTION", "INCOMING");
    private static final Set<String> LOSS_REASONS = Set.of("DAMAGED", "LOST", "EXPIRED");

    private final StockLevelRepository levels;
    private final StockMovementRepository movements;
    private final StockTransferRepository transfers;
    private final StockSupport support;
    private final CatalogLookup catalog;
    private final MerchantLookup merchants;
    private final AccessPolicy accessPolicy;
    private final ObjectProvider<IncomingStockLookup> incoming;

    public StockQueryService(StockLevelRepository levels, StockMovementRepository movements,
                             StockTransferRepository transfers, StockSupport support, CatalogLookup catalog,
                             MerchantLookup merchants, AccessPolicy accessPolicy,
                             ObjectProvider<IncomingStockLookup> incoming) {
        this.levels = levels;
        this.movements = movements;
        this.transfers = transfers;
        this.support = support;
        this.catalog = catalog;
        this.merchants = merchants;
        this.accessPolicy = accessPolicy;
        this.incoming = incoming;
    }

    /** Stock rows ordered by product, SKU and location (the simple table: on hand, reserved, available). */
    public PageView<StockView> list(Long locationId, String search, boolean lowOnly, int page, int size) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_VIEW);
        Matched matched = match(ctx, locationId, search, null, null, lowOnly ? "ATTENTION" : "ALL", false);
        if (matched.rows.isEmpty()) {
            return new PageView<>(List.of(), 0, clampSize(size), 0, 0);
        }
        List<StockLevel> sorted = matched.sorted();
        int safeSize = clampSize(size);
        int safePage = Math.max(page, 0);
        int from = Math.min(safePage * safeSize, sorted.size());
        int to = Math.min(from + safeSize, sorted.size());
        return new PageView<>(support.views(ctx, sorted.subList(from, to), matched.places), safePage, safeSize,
                sorted.size(), (int) Math.ceil(sorted.size() / (double) safeSize));
    }

    /**
     * The full picture per variant and location: on hand, reserved, available, pending, in transit and the
     * cumulative counters from the ledger. The status of the receptions decides what exists here: items of a
     * reception confirmed with the supplier appear as awaiting delivery even before any stock row exists, while
     * drafts and cancelled receptions never show. Filters are applied in the database where possible; the ordering
     * and the page cut run in memory over the matching rows.
     */
    public PageView<StockOverviewView> overview(Long locationId, String search, Long categoryId, Long productId,
                                                String status, int page, int size) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_VIEW);
        Matched matched = match(ctx, locationId, search, categoryId, productId, status, true);
        int safeSize = clampSize(size);
        int safePage = Math.max(page, 0);
        if (matched.rows.isEmpty()) {
            return new PageView<>(List.of(), safePage, safeSize, 0, 0);
        }
        List<StockLevel> sorted = matched.sorted();
        int from = Math.min(safePage * safeSize, sorted.size());
        List<StockLevel> slice = sorted.subList(from, Math.min(from + safeSize, sorted.size()));
        return new PageView<>(overviewRows(ctx, slice, matched.places, matched.expected), safePage, safeSize,
                sorted.size(), (int) Math.ceil(sorted.size() / (double) safeSize));
    }

    /** Items at or below their reorder level (judged on available units) in the caller's locations. */
    public List<StockView> low(Long locationId) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_VIEW);
        Map<Long, LocationView> places = support.readable(ctx, locationId);
        if (places.isEmpty()) {
            return List.of();
        }
        List<StockLevel> found = levels.findLow(ctx.merchantId(), places.keySet());
        return support.views(ctx, found, places);
    }

    /** Movement history, newest first, optionally limited to one kind of movement. */
    public PageView<MovementView> history(Long locationId, Long variantId, MovementType type, int page, int size) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_VIEW);
        Map<Long, LocationView> places = support.readable(ctx, locationId);
        int safeSize = clampSize(size);
        if (places.isEmpty()) {
            return new PageView<>(List.of(), 0, safeSize, 0, 0);
        }
        Page<StockMovement> found = movements.history(ctx.merchantId(), places.keySet(), locationId, variantId, type,
                PageRequest.of(Math.max(page, 0), safeSize));
        return new PageView<>(support.movementViews(ctx, found.getContent(), places), found.getNumber(),
                found.getSize(), found.getTotalElements(), found.getTotalPages());
    }

    /** Variant picker for the receive / transfer / count forms (any variant of the merchant, even with no stock). */
    public PageView<VariantRef> variants(String search, int page, int size) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_VIEW);
        return catalog.searchVariants(ctx.merchantId(), search, page, clampSize(size));
    }

    /** What the stock is worth at the average cost, per location the caller may see. Cost permission required. */
    public ValuationView valuation(Long locationId) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_COST_VIEW);
        accessPolicy.requirePermission(Permission.INVENTORY_VIEW);
        Map<Long, LocationView> places = support.readable(ctx, locationId);
        String currency = merchants.getView(ctx.merchantId()).currency();
        if (places.isEmpty()) {
            return new ValuationView(currency, 0, 0, Money.zero(), List.of());
        }
        Map<Long, ValuationView.Place> byPlace = new HashMap<>();
        for (Object[] row : levels.valuation(ctx.merchantId(), places.keySet())) {
            Long id = (Long) row[0];
            byPlace.put(id, new ValuationView.Place(id, places.get(id).name(), ((Number) row[1]).longValue(),
                    ((Number) row[2]).longValue(), Money.round(new BigDecimal(row[3].toString()))));
        }
        List<ValuationView.Place> rows = places.values().stream()
                .map(l -> byPlace.getOrDefault(l.id(), new ValuationView.Place(l.id(), l.name(), 0, 0, Money.zero())))
                .toList();
        return new ValuationView(currency, rows.stream().mapToLong(ValuationView.Place::items).sum(),
                rows.stream().mapToLong(ValuationView.Place::units).sum(),
                rows.stream().map(ValuationView.Place::value).reduce(Money.zero(), BigDecimal::add), rows);
    }

    /**
     * The rows that pass every filter, with what is needed to order them. With {@code includeExpected} the items of
     * receptions confirmed with the supplier are part of the picture even when nothing arrived yet (no stock row):
     * they become transient zero rows, never saved. Drafts and cancelled receptions expect nothing, so they never show.
     */
    private Matched match(MerchantContext ctx, Long locationId, String search, Long categoryId, Long productId,
                          String status, boolean includeExpected) {
        Map<Long, LocationView> places = support.readable(ctx, locationId);
        if (places.isEmpty()) {
            return new Matched(places, List.of(), Map.of(), Map.of());
        }
        String text = search == null ? "" : search.trim();
        boolean byVariant = !text.isEmpty() || categoryId != null || productId != null;
        List<Long> ids = byVariant ? catalog.findVariantIds(ctx.merchantId(), text, categoryId, productId) : List.of(-1L);
        if (byVariant && ids.isEmpty()) {
            return new Matched(places, List.of(), Map.of(), Map.of());
        }
        String wanted = status == null ? "ALL" : status.trim().toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(wanted)) {
            wanted = "ALL";
        }
        IncomingStockLookup incomingLookup = includeExpected ? incoming.getIfAvailable() : null;
        Map<String, IncomingStockLookup.Incoming> expected = incomingLookup == null ? Map.of()
                : incomingLookup.incoming(ctx.merchantId(), places.keySet());
        boolean onlyIncoming = "INCOMING".equals(wanted);
        List<StockLevel> rows = new ArrayList<>(levels.filter(ctx.merchantId(), places.keySet(), byVariant, ids,
                onlyIncoming ? "ALL" : wanted));
        Set<String> present = new HashSet<>();
        rows.forEach(s -> present.add(IncomingStockLookup.key(s.getLocationId(), s.getVariantId())));

        if (onlyIncoming) {
            rows.removeIf(s -> !expected.containsKey(IncomingStockLookup.key(s.getLocationId(), s.getVariantId())));
        } else if ("OUT".equals(wanted) || "ATTENTION".equals(wanted)) {
            // nothing on the shelf but a delivery is awaited: that is "expected", not "out of stock"
            rows.removeIf(s -> s.getQuantity() == 0
                    && expected.containsKey(IncomingStockLookup.key(s.getLocationId(), s.getVariantId())));
        }
        if ("ALL".equals(wanted) || onlyIncoming) {
            Set<Long> allowed = byVariant ? new HashSet<>(ids) : null;
            for (IncomingStockLookup.Incoming item : expected.values()) {
                String key = IncomingStockLookup.key(item.locationId(), item.variantId());
                if (!present.contains(key) && (allowed == null || allowed.contains(item.variantId()))) {
                    rows.add(new StockLevel(ctx.merchantId(), item.locationId(), item.variantId()));
                }
            }
        }
        Map<Long, VariantRef> refs = support.variants(ctx.merchantId(),
                rows.stream().map(StockLevel::getVariantId).distinct().toList());
        return new Matched(places, rows, refs, expected);
    }

    /** What an item at a location is: expected (nothing on the shelf, delivery awaited), out, low or in stock. */
    private static String stateOf(long onHand, long available, long pending, Long reorderLevel) {
        if (onHand == 0 && pending > 0) {
            return "EXPECTED";
        }
        if (available <= 0) {
            return "OUT_OF_STOCK";
        }
        return reorderLevel != null && available <= reorderLevel ? "LOW_STOCK" : "IN_STOCK";
    }

    private List<StockOverviewView> overviewRows(MerchantContext ctx, List<StockLevel> slice,
                                                 Map<Long, LocationView> places,
                                                 Map<String, IncomingStockLookup.Incoming> expected) {
        List<Long> variantIds = slice.stream().map(StockLevel::getVariantId).distinct().toList();
        Map<Long, VariantRef> refs = support.variants(ctx.merchantId(), variantIds);
        Map<String, long[]> ledger = new HashMap<>(); // received, sold, damagedLost, returned
        for (Object[] row : movements.ledgerTotals(ctx.merchantId(), places.keySet(), variantIds)) {
            long[] sums = ledger.computeIfAbsent(IncomingStockLookup.key((Long) row[0], (Long) row[1]),
                    k -> new long[4]);
            long units = ((Number) row[4]).longValue();
            MovementType type = (MovementType) row[2];
            if (type == MovementType.RECEIPT) {
                sums[0] += units;
            } else if (type == MovementType.SALE) {
                sums[1] += -units;
            } else if (type == MovementType.RETURN) {
                sums[3] += units;
            } else if (type == MovementType.ADJUSTMENT && row[3] != null && LOSS_REASONS.contains((String) row[3])
                    && units < 0) {
                sums[2] += -units;
            }
        }
        Map<String, Long> travelling = new HashMap<>();
        for (Object[] row : transfers.inTransit(ctx.merchantId(), places.keySet())) {
            travelling.put(IncomingStockLookup.key((Long) row[0], (Long) row[1]), ((Number) row[2]).longValue());
        }
        boolean showCost = StockSupport.canSeeCosts(ctx);
        return slice.stream().map(s -> {
            String key = IncomingStockLookup.key(s.getLocationId(), s.getVariantId());
            VariantRef v = refs.get(s.getVariantId());
            LocationView l = places.get(s.getLocationId());
            long[] sums = ledger.getOrDefault(key, new long[4]);
            IncomingStockLookup.Incoming open = expected.get(key);
            long pending = open == null ? 0 : open.units();
            long available = s.getAvailableQuantity();
            return new StockOverviewView(s.getLocationId(), l == null ? null : l.name(), s.getVariantId(),
                    v == null ? null : v.productId(), v == null ? null : v.productName(), v == null ? null : v.sku(),
                    v == null ? "" : v.optionLabel(), v == null ? null : v.categoryName(),
                    v == null ? null : v.subCategoryName(), v == null ? "UNIT" : v.unitOfMeasure(), s.getQuantity(),
                    s.getReservedQuantity(), available, pending, travelling.getOrDefault(key, 0L), sums[0], sums[1],
                    sums[2], sums[3], s.getReorderLevel(),
                    stateOf(s.getQuantity(), available, pending, s.getReorderLevel()),
                    showCost ? s.getAvgUnitCost() : null, showCost ? s.getStockValue() : null,
                    open == null ? List.of() : open.sources());
        }).toList();
    }

    private record Matched(Map<Long, LocationView> places, List<StockLevel> rows, Map<Long, VariantRef> refs,
                           Map<String, IncomingStockLookup.Incoming> expected) {

        /** By product name, then SKU, then location. */
        List<StockLevel> sorted() {
            return rows.stream().sorted(Comparator
                    .comparing((StockLevel s) -> name(refs.get(s.getVariantId())))
                    .thenComparing(s -> sku(refs.get(s.getVariantId())))
                    .thenComparing(s -> places.get(s.getLocationId()) == null ? ""
                            : places.get(s.getLocationId()).name())).toList();
        }

        private static String name(VariantRef v) {
            return v == null ? "" : v.productName().toLowerCase(Locale.ROOT);
        }

        private static String sku(VariantRef v) {
            return v == null ? "" : v.sku();
        }
    }

    private static int clampSize(int size) {
        return Math.min(Math.max(size, 1), 100);
    }
}
