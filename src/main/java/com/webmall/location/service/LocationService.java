package com.webmall.location.service;

import com.webmall.location.api.LocationRequest;
import com.webmall.location.api.LocationView;
import com.webmall.location.domain.Location;
import com.webmall.location.repository.LocationRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.webmall.location.service.LocationMapper.applyDetails;
import static com.webmall.location.service.LocationMapper.toView;

@Service
public class LocationService {

    private final LocationRepository locations;
    private final LocationRules rules;
    private final AccessPolicy accessPolicy;

    public LocationService(LocationRepository locations, LocationRules rules, AccessPolicy accessPolicy) {
        this.locations = locations;
        this.rules = rules;
        this.accessPolicy = accessPolicy;
    }

    /** Owners see every location of the merchant; managers and staff only the ones they are assigned to. */
    @Transactional(readOnly = true)
    public List<LocationView> list() {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.LOCATION_VIEW);
        List<Location> found = ctx.isOwner()
                ? locations.findByMerchantIdOrderByTypeAscNameAsc(ctx.merchantId())
                : locations.findByMerchantIdAndIdInOrderByTypeAscNameAsc(ctx.merchantId(), ctx.locationIds());
        return found.stream().map(LocationMapper::toView).toList();
    }

    @Transactional(readOnly = true)
    public LocationView get(Long id) {
        MerchantContext ctx = accessPolicy.requireLocationAccess(Permission.LOCATION_VIEW, id);
        return toView(load(ctx.merchantId(), id));
    }

    @Transactional
    public LocationView create(LocationRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.LOCATION_CREATE);
        String code = request.code().trim().toUpperCase();
        if (locations.existsByMerchantIdAndCodeIgnoreCase(ctx.merchantId(), code)) {
            throw new BusinessRuleException("Location code '" + code + "' is already used");
        }
        rules.validateHours(request);
        Location location = new Location();
        location.setMerchantId(ctx.merchantId());
        location.setCode(code);
        location.setType(request.type());
        location.setParentId(rules.resolveParent(ctx.merchantId(), request.type(), request.parentId()));
        applyDetails(location, request);
        return toView(locations.save(location));
    }

    /** Type, code and default flag are fixed after creation; everything else is editable. */
    @Transactional
    public LocationView update(Long id, LocationRequest request) {
        MerchantContext ctx = accessPolicy.requireLocationAccess(Permission.LOCATION_UPDATE, id);
        Location location = load(ctx.merchantId(), id);
        if (request.version() == null || !request.version().equals(location.getVersion())) {
            throw new BusinessRuleException("This location was changed by someone else. Reload and retry.");
        }
        rules.validateHours(request);
        if (ctx.isOwner()) {
            location.setParentId(rules.resolveParent(ctx.merchantId(), location.getType(), request.parentId()));
        }
        applyDetails(location, request);
        return toView(locations.saveAndFlush(location));
    }

    @Transactional
    public LocationView setActive(Long id, boolean active) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.LOCATION_STATUS);
        Location location = load(ctx.merchantId(), id);
        rules.checkStatusChange(location, active);
        location.setActive(active);
        return toView(locations.saveAndFlush(location));
    }

    private Location load(Long merchantId, Long id) {
        return locations.findByIdAndMerchantId(id, merchantId)
                .orElseThrow(() -> new NotFoundException("Location", id));
    }
}
