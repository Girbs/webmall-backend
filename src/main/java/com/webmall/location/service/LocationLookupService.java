package com.webmall.location.service;

import com.webmall.location.api.LocationLookup;
import com.webmall.location.api.LocationView;
import com.webmall.location.repository.LocationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** {@link LocationLookup} implementation: always filters by merchant, so other modules cannot cross tenants. */
@Service
@Transactional(readOnly = true)
public class LocationLookupService implements LocationLookup {

    private final LocationRepository locations;

    public LocationLookupService(LocationRepository locations) {
        this.locations = locations;
    }

    @Override
    public Optional<LocationView> find(Long merchantId, Long locationId) {
        return locations.findByIdAndMerchantId(locationId, merchantId).map(LocationMapper::toView);
    }

    @Override
    public List<LocationView> findAll(Long merchantId, Collection<Long> locationIds) {
        if (locationIds.isEmpty()) {
            return List.of();
        }
        return locations.findByMerchantIdAndIdInOrderByTypeAscNameAsc(merchantId, locationIds).stream()
                .map(LocationMapper::toView).toList();
    }

    @Override
    public List<LocationView> findByMerchant(Long merchantId) {
        return locations.findByMerchantIdOrderByTypeAscNameAsc(merchantId).stream()
                .map(LocationMapper::toView).toList();
    }

    @Override
    public boolean isActive(Long merchantId, Long locationId) {
        return locations.findByIdAndMerchantId(locationId, merchantId)
                .map(l -> l.isActive()).orElse(false);
    }
}
