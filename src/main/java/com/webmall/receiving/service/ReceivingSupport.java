package com.webmall.receiving.service;

import com.webmall.catalog.api.CatalogLookup;
import com.webmall.catalog.api.VariantPricing;
import com.webmall.catalog.api.VariantRef;
import com.webmall.location.api.LocationLookup;
import com.webmall.location.api.LocationView;
import com.webmall.merchant.api.MerchantLookup;
import com.webmall.merchant.api.MerchantView;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.ForbiddenException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import com.webmall.stock.api.StockLookup;
import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Location scoping, catalog checks and business settings shared by the receiving services (other modules via api). */
@Component
class ReceivingSupport {

    private final LocationLookup locations;
    private final CatalogLookup catalog;
    private final MerchantLookup merchants;
    private final StockLookup stock;

    ReceivingSupport(LocationLookup locations, CatalogLookup catalog, MerchantLookup merchants, StockLookup stock) {
        this.locations = locations;
        this.catalog = catalog;
        this.merchants = merchants;
        this.stock = stock;
    }

    /** What the location holds right now of each item (items that never had stock there are absent). */
    Map<Long, StockLookup.Level> levelsAt(Long merchantId, Long locationId, Collection<Long> variantIds) {
        return stock.levelsAt(merchantId, locationId, variantIds);
    }

    /** A location the caller may receive goods into: of their merchant, inside their scope and active. */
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

    Map<Long, LocationView> allLocations(Long merchantId) {
        return locations.findByMerchant(merchantId).stream()
                .collect(Collectors.toMap(LocationView::id, Function.identity()));
    }

    Map<Long, VariantRef> variants(Long merchantId, Collection<Long> ids) {
        return catalog.findVariants(merchantId, ids).stream()
                .collect(Collectors.toMap(VariantRef::variantId, Function.identity()));
    }

    /** Catalog selling price and declared cost per variant. */
    Map<Long, VariantPricing> pricing(Long merchantId, Collection<Long> ids) {
        return catalog.findPricing(merchantId, ids).stream()
                .collect(Collectors.toMap(VariantPricing::variantId, Function.identity()));
    }

    /** Every id must belong to the merchant and be receivable (live product, active variant). */
    Map<Long, VariantRef> receivableVariants(Long merchantId, Collection<Long> ids) {
        Map<Long, VariantRef> found = variants(merchantId, Set.copyOf(ids));
        for (Long id : ids) {
            VariantRef ref = found.get(id);
            if (ref == null) {
                throw new NotFoundException("Variant", id);
            }
            if (ref.productArchived()) {
                throw new BusinessRuleException("'" + ref.productName() + "' is archived; restore it before receiving it");
            }
            if (!ref.variantActive()) {
                throw new BusinessRuleException("The variant " + ref.sku() + " is inactive and cannot be received");
            }
        }
        return found;
    }

    MerchantView merchant(Long merchantId) {
        return merchants.getView(merchantId);
    }

    LocalDate today(MerchantView merchant) {
        try {
            return LocalDate.now(ZoneId.of(merchant.timezone()));
        } catch (DateTimeException | NullPointerException e) {
            return LocalDate.now(java.time.ZoneOffset.UTC);
        }
    }

    static boolean canSeeCosts(MerchantContext ctx) {
        return ctx.can(Permission.INVENTORY_COST_VIEW);
    }

    static String clean(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }
}
