package com.webmall.location.api;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Read-only facade other modules (inventory, orders, pos, ...) use to check locations, so they depend on this
 * interface instead of the location module's entities or repositories.
 */
public interface LocationLookup {

    /** The location if it belongs to the merchant, regardless of the caller's own location scope. */
    Optional<LocationView> find(Long merchantId, Long locationId);

    List<LocationView> findAll(Long merchantId, Collection<Long> locationIds);

    /** Every location of the merchant (active or not), ordered by type then name. */
    List<LocationView> findByMerchant(Long merchantId);

    /** True when the location exists, belongs to the merchant and is active. */
    boolean isActive(Long merchantId, Long locationId);
}
