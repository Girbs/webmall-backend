package com.webmall.location.service;

import com.webmall.location.domain.Location;
import com.webmall.location.domain.LocationType;
import com.webmall.location.domain.OperatingHours;
import com.webmall.location.repository.LocationRepository;
import com.webmall.merchant.api.MerchantRegisteredEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalTime;

/**
 * Creates the default branch when a merchant registers. It runs synchronously inside the registration
 * transaction (plain @EventListener), so a merchant never exists without its default branch.
 */
@Component
public class DefaultBranchProvisioner {

    public static final String DEFAULT_BRANCH_CODE = "MAIN";

    private final LocationRepository locations;

    public DefaultBranchProvisioner(LocationRepository locations) {
        this.locations = locations;
    }

    @EventListener
    @Order(1)
    public void onMerchantRegistered(MerchantRegisteredEvent event) {
        Location branch = new Location();
        branch.setMerchantId(event.merchantId());
        branch.setCode(DEFAULT_BRANCH_CODE);
        branch.setName(event.displayName() + " - Main Branch");
        branch.setType(LocationType.BRANCH);
        branch.setDefaultLocation(true);
        branch.setActive(true);
        branch.setEmail(event.email());
        branch.setPhone(event.phone());
        branch.setCountry(event.country());
        for (int day = 1; day <= 7; day++) {
            boolean weekend = day >= 6;
            branch.getOperatingHours().add(new OperatingHours(day, weekend,
                    weekend ? null : LocalTime.of(9, 0), weekend ? null : LocalTime.of(17, 0)));
        }
        locations.save(branch);
    }
}
