package com.webmall.orders.service;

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
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Location scoping, catalog checks and business settings shared by the order services (other modules via api). */
@Component
class OrderSupport {

    private final LocationLookup locations;
    private final CatalogLookup catalog;
    private final MerchantLookup merchants;

    OrderSupport(LocationLookup locations, CatalogLookup catalog, MerchantLookup merchants) {
        this.locations = locations;
        this.catalog = catalog;
        this.merchants = merchants;
    }

    /** A location the caller may sell from: of their merchant, inside their scope and active. */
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

    /** Every id must belong to the merchant and be sellable (live product, active variant). */
    Map<Long, VariantRef> sellableVariants(Long merchantId, Collection<Long> ids) {
        Map<Long, VariantRef> found = catalog.findVariants(merchantId, Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(VariantRef::variantId, Function.identity()));
        for (Long id : ids) {
            VariantRef ref = found.get(id);
            if (ref == null) {
                throw new NotFoundException("Variant", id);
            }
            if (ref.productArchived()) {
                throw new BusinessRuleException("'" + ref.productName() + "' is archived and cannot be sold");
            }
            if (!ref.variantActive()) {
                throw new BusinessRuleException("The variant " + ref.sku() + " is inactive and cannot be sold");
            }
        }
        return found;
    }

    /** Catalog selling price per variant. */
    Map<Long, VariantPricing> pricing(Long merchantId, Collection<Long> ids) {
        return catalog.findPricing(merchantId, ids).stream()
                .collect(Collectors.toMap(VariantPricing::variantId, Function.identity()));
    }

    MerchantView merchant(Long merchantId) {
        return merchants.getView(merchantId);
    }

    static String clean(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }
}
