package com.webmall.location.service;

import com.webmall.location.api.LocationRequest;
import com.webmall.location.api.OperatingHoursDto;
import com.webmall.location.domain.Location;
import com.webmall.location.domain.LocationType;
import com.webmall.location.repository.LocationRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;

/** Business rules for the location hierarchy and operating hours, kept apart from the CRUD orchestration. */
@Component
class LocationRules {

    private final LocationRepository locations;

    LocationRules(LocationRepository locations) {
        this.locations = locations;
    }

    /**
     * Branches never have a parent. A store or warehouse may sit under an active branch of the same merchant.
     * Returns the parent id to store (or null).
     */
    Long resolveParent(Long merchantId, LocationType type, Long requestedParentId) {
        if (type == LocationType.BRANCH) {
            if (requestedParentId != null) {
                throw new BusinessRuleException("A branch cannot have a parent");
            }
            return null;
        }
        if (requestedParentId == null) {
            return null;
        }
        Location parent = locations.findByIdAndMerchantId(requestedParentId, merchantId)
                .orElseThrow(() -> new NotFoundException("Location", requestedParentId));
        if (parent.getType() != LocationType.BRANCH) {
            throw new BusinessRuleException("A store or warehouse can only belong to a branch");
        }
        if (!parent.isActive()) {
            throw new BusinessRuleException("The parent branch is inactive");
        }
        return parent.getId();
    }

    void validateHours(LocationRequest request) {
        if (request.operatingHours() == null) {
            return;
        }
        Set<Integer> days = new HashSet<>();
        for (OperatingHoursDto h : request.operatingHours()) {
            if (!days.add(h.dayOfWeek())) {
                throw new BusinessRuleException("Operating hours are defined twice for day " + h.dayOfWeek());
            }
            boolean invalid = !h.closed()
                    && (h.opensAt() == null || h.closesAt() == null || !h.opensAt().isBefore(h.closesAt()));
            if (invalid) {
                throw new BusinessRuleException("Day " + h.dayOfWeek() + ": opening time must be before closing time");
            }
        }
    }

    boolean hasActiveChildren(Location branch) {
        return locations.findByMerchantIdOrderByTypeAscNameAsc(branch.getMerchantId()).stream()
                .anyMatch(l -> branch.getId().equals(l.getParentId()) && l.isActive());
    }

    /** Rules for switching a location on or off. */
    void checkStatusChange(Location location, boolean active) {
        if (!active && location.isDefaultLocation()) {
            throw new BusinessRuleException("The default branch cannot be deactivated");
        }
        if (!active && location.getType() == LocationType.BRANCH && hasActiveChildren(location)) {
            throw new BusinessRuleException("Deactivate this branch's stores and warehouses first");
        }
        if (active && location.getParentId() != null) {
            boolean parentActive = locations.findByIdAndMerchantId(location.getParentId(), location.getMerchantId())
                    .map(Location::isActive).orElse(false);
            if (!parentActive) {
                throw new BusinessRuleException("Activate the parent branch first");
            }
        }
    }
}
