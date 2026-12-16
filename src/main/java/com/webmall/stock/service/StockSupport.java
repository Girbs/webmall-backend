package com.webmall.stock.service;

import com.webmall.catalog.api.CatalogLookup;
import com.webmall.catalog.api.VariantPricing;
import com.webmall.catalog.api.VariantRef;
import com.webmall.location.api.LocationLookup;
import com.webmall.location.api.LocationView;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.ForbiddenException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.finance.Money;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import com.webmall.stock.api.MovementView;
import com.webmall.stock.api.StockLineRequest;
import com.webmall.stock.api.StockView;
import com.webmall.stock.api.TransferView;
import com.webmall.stock.domain.StockLevel;
import com.webmall.stock.domain.StockMovement;
import com.webmall.stock.domain.StockTransfer;
import com.webmall.stock.domain.StockTransferLine;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Location scoping and view building shared by the stock services. Other modules are reached via their api only. */
@Component
class StockSupport {

    private final LocationLookup locations;
    private final CatalogLookup catalog;

    StockSupport(LocationLookup locations, CatalogLookup catalog) {
        this.locations = locations;
        this.catalog = catalog;
    }

    /** Locations the caller may read: all of the merchant's for owners, the assigned ones otherwise. */
    Map<Long, LocationView> readable(MerchantContext ctx, Long requestedLocationId) {
        Map<Long, LocationView> all = locations.findByMerchant(ctx.merchantId()).stream()
                .filter(l -> ctx.canAccessLocation(l.id()))
                .collect(Collectors.toMap(LocationView::id, Function.identity(), (a, b) -> a, LinkedHashMap::new));
        if (requestedLocationId == null) {
            return all;
        }
        LocationView one = all.get(requestedLocationId);
        if (one == null) {
            throw locations.find(ctx.merchantId(), requestedLocationId).isPresent()
                    ? new ForbiddenException("You are not assigned to this location")
                    : new NotFoundException("Location", requestedLocationId);
        }
        return Map.of(one.id(), one);
    }

    /** A location the caller may change stock in: of their merchant, inside their scope and active. */
    LocationView writable(MerchantContext ctx, Long locationId) {
        LocationView location = locations.find(ctx.merchantId(), locationId)
                .orElseThrow(() -> new NotFoundException("Location", locationId));
        if (!ctx.canAccessLocation(locationId)) {
            throw new ForbiddenException("You are not assigned to the location '" + location.name() + "'");
        }
        if (!location.active()) {
            throw new BusinessRuleException("The location '" + location.name() + "' is inactive");
        }
        return location;
    }

    Map<Long, VariantRef> variants(Long merchantId, Collection<Long> ids) {
        return catalog.findVariants(merchantId, ids).stream()
                .collect(Collectors.toMap(VariantRef::variantId, Function.identity()));
    }

    /** Every id must belong to the merchant. */
    Map<Long, VariantRef> requireVariants(Long merchantId, Collection<Long> ids) {
        Map<Long, VariantRef> found = variants(merchantId, Set.copyOf(ids));
        for (Long id : ids) {
            if (!found.containsKey(id)) {
                throw new NotFoundException("Variant", id);
            }
        }
        return found;
    }

    List<StockView> views(MerchantContext ctx, List<StockLevel> levels, Map<Long, LocationView> known) {
        Map<Long, VariantRef> refs = variants(ctx.merchantId(), levels.stream().map(StockLevel::getVariantId).toList());
        Map<Long, LocationView> places = known.isEmpty() ? locationsById(ctx.merchantId()) : known;
        boolean showCost = canSeeCosts(ctx);
        return levels.stream()
                .map(s -> view(s, refs.get(s.getVariantId()), places.get(s.getLocationId()), showCost)).toList();
    }

    /** Costs and valuation are business-sensitive: only roles with the cost permission ever receive them. */
    static boolean canSeeCosts(MerchantContext ctx) {
        return ctx.can(Permission.INVENTORY_COST_VIEW);
    }

    /** Declared catalog cost per variant (variants without one are absent). Used when a unit's cost is unknown. */
    Map<Long, BigDecimal> declaredCosts(Long merchantId, Collection<Long> ids) {
        Map<Long, BigDecimal> costs = new HashMap<>();
        for (VariantPricing p : catalog.findPricing(merchantId, ids)) {
            if (p.costPrice() != null) {
                costs.put(p.variantId(), p.costPrice());
            }
        }
        return costs;
    }

    List<MovementView> movementViews(MerchantContext ctx, List<StockMovement> rows, Map<Long, LocationView> known) {
        Map<Long, VariantRef> refs = variants(ctx.merchantId(), rows.stream().map(StockMovement::getVariantId).toList());
        boolean showCost = canSeeCosts(ctx);
        return rows.stream().map(m -> {
            VariantRef v = refs.get(m.getVariantId());
            LocationView l = known.get(m.getLocationId());
            return new MovementView(m.getId(), m.getCreatedAt(), m.getCreatedBy(), m.getType(), m.getLocationId(),
                    l == null ? null : l.name(), m.getVariantId(), v == null ? null : v.productName(),
                    v == null ? null : v.sku(), v == null ? "" : v.optionLabel(), m.getQuantityChange(),
                    m.getQuantityAfter(), m.getReason(), m.getReference(), m.getNote(), m.getBatchId(),
                    m.getSourceType(), m.getSourceId(), showCost ? m.getUnitCost() : null,
                    showCost ? m.getValueChange() : null);
        }).toList();
    }

    TransferView transferView(MerchantContext ctx, StockTransfer t, Map<Long, VariantRef> refs,
                              Map<Long, LocationView> places) {
        boolean showCost = canSeeCosts(ctx);
        List<TransferView.Line> lines = t.getLines().stream().map(l -> {
            VariantRef v = refs.get(l.getVariantId());
            return new TransferView.Line(l.getVariantId(), v == null ? null : v.productName(),
                    v == null ? null : v.sku(), v == null ? "" : v.optionLabel(), l.getQuantity(),
                    showCost ? l.getUnitCost() : null);
        }).toList();
        long units = t.getLines().stream().mapToLong(StockTransferLine::getQuantity).sum();
        BigDecimal value = t.getLines().stream().map(l -> Money.times(l.getUnitCost(), l.getQuantity()))
                .reduce(Money.zero(), BigDecimal::add);
        LocationView from = places.get(t.getFromLocationId());
        LocationView to = places.get(t.getToLocationId());
        return new TransferView(t.getId(), t.getReference(), t.getExternalRef(), t.getFromLocationId(),
                from == null ? null : from.name(), t.getToLocationId(), to == null ? null : to.name(),
                t.getStatus().name(), t.getNote(), t.getDispatchedAt(), t.getDispatchedBy(), t.getReceivedAt(),
                t.getReceivedBy(), t.getCancelledAt(), t.getCancelledBy(), units, showCost ? value : null, lines);
    }

    Map<Long, LocationView> locationsById(Long merchantId) {
        return locations.findByMerchant(merchantId).stream()
                .collect(Collectors.toMap(LocationView::id, Function.identity()));
    }

    /** Lines for the same variant are added together, so "5 + 3" and "8" behave the same. */
    static Map<Long, Long> mergeLines(List<StockLineRequest> lines) {
        Map<Long, Long> merged = new LinkedHashMap<>();
        lines.forEach(line -> merged.merge(line.variantId(), line.quantity(), Long::sum));
        return merged;
    }

    static String clean(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    /** Receiving needs a live product and an active variant. */
    static void requireReceivable(VariantRef ref) {
        if (ref.productArchived()) {
            throw new BusinessRuleException("'" + ref.productName() + "' is archived; restore it before receiving stock");
        }
        if (!ref.variantActive()) {
            throw new BusinessRuleException("The variant " + ref.sku() + " is inactive and cannot receive stock");
        }
    }

    private static StockView view(StockLevel s, VariantRef v, LocationView l, boolean showCost) {
        long available = s.getAvailableQuantity();
        boolean low = s.getReorderLevel() != null && available <= s.getReorderLevel();
        return new StockView(s.getLocationId(), l == null ? null : l.name(), s.getVariantId(),
                v == null ? null : v.productId(), v == null ? null : v.productName(), v == null ? null : v.sku(),
                v == null ? "" : v.optionLabel(), s.getQuantity(), s.getReservedQuantity(), available,
                s.getReorderLevel(), low, available <= 0, showCost ? s.getAvgUnitCost() : null,
                showCost ? s.getStockValue() : null);
    }
}
