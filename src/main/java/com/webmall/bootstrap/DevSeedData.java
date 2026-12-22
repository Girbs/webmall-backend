package com.webmall.bootstrap;

import com.webmall.identity.api.UserRequest;
import com.webmall.identity.repository.MerchantUserRepository;
import com.webmall.identity.service.UserService;
import com.webmall.location.api.LocationRequest;
import com.webmall.location.api.LocationView;
import com.webmall.location.domain.LocationType;
import com.webmall.location.service.LocationService;
import com.webmall.merchant.api.MerchantRegistrationView;
import com.webmall.merchant.api.RegisterMerchantRequest;
import com.webmall.merchant.domain.BusinessCategory;
import com.webmall.merchant.domain.MerchantType;
import com.webmall.merchant.repository.MerchantRepository;
import com.webmall.merchant.service.MerchantService;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.MerchantContextHolder;
import com.webmall.shared.security.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * DEVELOPMENT ONLY demo data (enabled by webmall.seed.enabled, true only in the 'dev' profile). It goes through
 * the real application services, so seeded data obeys the same business rules as the API, and it only runs
 * while the database holds no merchants - restarting never duplicates it.
 */
@Component
@ConditionalOnProperty(name = "webmall.seed.enabled", havingValue = "true")
public class DevSeedData implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevSeedData.class);

    private final MerchantRepository merchants;
    private final MerchantUserRepository users;
    private final MerchantService merchantService;
    private final LocationService locationService;
    private final UserService userService;

    public DevSeedData(MerchantRepository merchants, MerchantUserRepository users, MerchantService merchantService,
                       LocationService locationService, UserService userService) {
        this.merchants = merchants;
        this.users = users;
        this.merchantService = merchantService;
        this.locationService = locationService;
        this.userService = userService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (merchants.count() > 0) {
            return;
        }
        seedEnterprise();
        seedSoloServiceProvider();
        log.info("Development seed data loaded (merchants: {}, users: {})", merchants.count(), users.count());
    }

    /** A multi-location enterprise selling online and in store, with a manager and a staff member. */
    private void seedEnterprise() {
        MerchantRegistrationView merchant = merchantService.register(new RegisterMerchantRequest(
                "Maple Trading Inc.", "Maple Trading", MerchantType.ENTERPRISE, BusinessCategory.RETAIL,
                "REG-2024-0042", "TAX-778899", "contact@maple.demo.webmall.test", "+1 514 555 0100",
                "CA", "CAD", "America/Toronto", true, true, false,
                "Olivia Owner", "owner@demo.webmall.test"));
        actAsOwner(merchant.companyId(), "owner@demo.webmall.test", () -> {
            LocationView main = locationService.list().get(0);
            LocationView store = locationService.create(location("DT01", "Downtown Store", LocationType.STORE,
                    main.id(), "123 Main St", "Montreal"));
            locationService.create(location("WH01", "Central Warehouse", LocationType.WAREHOUSE,
                    main.id(), "9 Industrial Rd", "Laval"));
            locationService.create(location("EAST", "East Branch", LocationType.BRANCH,
                    null, "77 East Ave", "Quebec City"));
            userService.create(new UserRequest("manager@demo.webmall.test", "Marc Manager", Role.MANAGER, true,
                    Set.of(main.id(), store.id()), null));
            userService.create(new UserRequest("staff@demo.webmall.test", "Sara Staff", Role.STAFF, true,
                    Set.of(store.id()), null));
        });
    }

    /** An individual offering services only - exercises the "no inventory noise" adaptive navigation. */
    private void seedSoloServiceProvider() {
        merchantService.register(new RegisterMerchantRequest(
                "Jane Doe Event Planning", "Jane Events", MerchantType.INDIVIDUAL, BusinessCategory.EVENTS,
                null, null, "jane@events.demo.webmall.test", null,
                "CA", "CAD", "America/Toronto", false, false, true,
                "Jane Doe", "solo@demo.webmall.test"));
    }

    private void actAsOwner(Long merchantId, String email, Runnable action) {
        MerchantContext owner = users.findByEmailIgnoreCase(email)
                .map(u -> new MerchantContext(u.getId(), merchantId, u.getEmail(), u.getFullName(), Role.OWNER,
                        Set.of()))
                .orElseThrow();
        MerchantContextHolder.set(owner);
        try {
            action.run();
        } finally {
            MerchantContextHolder.clear();
        }
    }

    private static LocationRequest location(String code, String name, LocationType type, Long parentId,
                                            String address, String city) {
        return new LocationRequest(code, name, type, parentId, null, "+1 514 555 01" + code.length() + "0",
                address, null, city, "QC", null, "CA", null, null, null);
    }
}
