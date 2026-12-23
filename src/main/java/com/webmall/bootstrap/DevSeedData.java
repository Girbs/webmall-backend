package com.webmall.bootstrap;

import com.webmall.identity.api.AuthorizationDtos.RoleRequest;
import com.webmall.identity.api.AuthorizationDtos.RoleView;
import com.webmall.identity.api.CustomerDtos.AddressRequest;
import com.webmall.identity.api.CustomerDtos.RegisterCustomerRequest;
import com.webmall.identity.api.UserRequest;
import com.webmall.identity.api.UserRequest.Assignment;
import com.webmall.identity.repository.CompanyUserRepository;
import com.webmall.identity.repository.CustomerRepository;
import com.webmall.identity.security.CompanyContexts;
import com.webmall.identity.security.CustomerContexts;
import com.webmall.identity.service.CustomerAddressService;
import com.webmall.identity.service.CustomerService;
import com.webmall.identity.service.PermissionSetService;
import com.webmall.identity.service.RoleService;
import com.webmall.identity.service.UserService;
import com.webmall.branch.api.BranchRequest;
import com.webmall.branch.api.BranchView;
import com.webmall.branch.domain.BranchType;
import com.webmall.branch.service.BranchService;
import com.webmall.company.api.CompanyRegistrationView;
import com.webmall.company.api.RegisterCompanyRequest;
import com.webmall.company.domain.BusinessCategory;
import com.webmall.company.domain.MerchantType;
import com.webmall.company.repository.CompanyRepository;
import com.webmall.company.service.CompanyService;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextHolder;
import com.webmall.shared.security.CustomerContext;
import com.webmall.shared.security.CustomerContextHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * DEVELOPMENT ONLY demo data (enabled by webmall.seed.enabled, true only in the 'dev' profile). It goes through
 * the real application services, so seeded data obeys the same business rules as the API, and it only runs
 * while the database holds no companies - restarting never duplicates it.
 */
@Component
@ConditionalOnProperty(name = "webmall.seed.enabled", havingValue = "true")
public class DevSeedData implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevSeedData.class);

    private final CompanyRepository companies;
    private final CompanyUserRepository users;
    private final CompanyService companyService;
    private final BranchService branchService;
    private final UserService userService;
    private final RoleService roleService;
    private final PermissionSetService permissionSetService;
    private final CustomerService customerService;
    private final CustomerAddressService customerAddressService;
    private final CustomerRepository customers;

    public DevSeedData(CompanyRepository companies, CompanyUserRepository users, CompanyService companyService,
                       BranchService branchService, UserService userService, RoleService roleService,
                       PermissionSetService permissionSetService, CustomerService customerService,
                       CustomerAddressService customerAddressService, CustomerRepository customers) {
        this.companies = companies;
        this.users = users;
        this.companyService = companyService;
        this.branchService = branchService;
        this.userService = userService;
        this.roleService = roleService;
        this.permissionSetService = permissionSetService;
        this.customerService = customerService;
        this.customerAddressService = customerAddressService;
        this.customers = customers;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (companies.count() > 0) {
            return;
        }
        seedEnterprise();
        seedSoloServiceProvider();
        seedCustomer();
        log.info("Development seed data loaded (companies: {}, users: {})", companies.count(), users.count());
    }

    /** A shopper with one address: customers belong to no company, so this is seeded on its own. */
    private void seedCustomer() {
        customerService.register(new RegisterCustomerRequest("customer@demo.webmall.test", "Cora Customer", null));
        CustomerContext shopper = customers.findByUserEmailIgnoreCase("customer@demo.webmall.test")
                .flatMap(CustomerContexts::of).orElseThrow();
        CustomerContextHolder.set(shopper);
        try {
            customerAddressService.create(new AddressRequest("Home", "Cora Customer", null, "45 Elm Street", null,
                    "Montreal", "QC", "H2X 1Y4", "CA", true, null, null));
        } finally {
            CustomerContextHolder.clear();
        }
    }

    /** A multi-branch enterprise selling online and in store, with a manager and a staff member. */
    private void seedEnterprise() {
        CompanyRegistrationView company = companyService.register(new RegisterCompanyRequest(
                "Maple Trading Inc.", "Maple Trading", MerchantType.ENTERPRISE, BusinessCategory.RETAIL,
                "REG-2024-0042", "TAX-778899", "contact@maple.demo.webmall.test", "+1 514 555 0100",
                "CA", "CAD", "America/Toronto", true, true, false,
                "Olivia Owner", "owner@demo.webmall.test"));
        actAsOwner(company.companyId(), "owner@demo.webmall.test", () -> {
            BranchView main = branchService.list().get(0);
            BranchView store = branchService.create(branch("DT01", "Downtown Store", BranchType.RETAIL_STORE,
                    "123 Main St", "Montreal"));
            branchService.create(branch("WH01", "Central Warehouse", BranchType.WAREHOUSE,
                    "9 Industrial Rd", "Laval"));
            branchService.create(branch("EAST", "East Office", BranchType.OFFICE,
                    "77 East Ave", "Quebec City"));
            RoleView manager = roleFor("Manager", "Runs the branches they are assigned to", "MERCHANT_MANAGER");
            RoleView staff = roleFor("Staff", "Day-to-day work in the branches they are assigned to", "MERCHANT_STAFF");
            userService.create(new UserRequest("manager@demo.webmall.test", "Marc Manager", null, RecordStatus.ACTIVE,
                    List.of(new Assignment(main.id(), manager.id()), new Assignment(store.id(), manager.id())), null));
            userService.create(new UserRequest("staff@demo.webmall.test", "Sara Staff", null, RecordStatus.ACTIVE,
                    List.of(new Assignment(store.id(), staff.id())), null));
        });
    }

    /** A company role bundling one standard (global) permission set, created through the real service. */
    private RoleView roleFor(String name, String description, String standardSet) {
        Long setId = permissionSetService.list().stream()
                .filter(s -> !s.custom() && s.name().equals(standardSet))
                .findFirst().orElseThrow().id();
        return roleService.create(new RoleRequest(name, description, RecordStatus.ACTIVE, Set.of(setId), null));
    }

    /** An individual offering services only - exercises the "no inventory noise" adaptive navigation. */
    private void seedSoloServiceProvider() {
        companyService.register(new RegisterCompanyRequest(
                "Jane Doe Event Planning", "Jane Events", MerchantType.INDIVIDUAL, BusinessCategory.EVENTS,
                null, null, "jane@events.demo.webmall.test", null,
                "CA", "CAD", "America/Toronto", false, false, true,
                "Jane Doe", "solo@demo.webmall.test"));
    }

    private void actAsOwner(Long companyId, String email, Runnable action) {
        CompanyContext owner = users.findByUserEmailIgnoreCaseOrderByIdAsc(email).stream()
                .filter(m -> m.getCompanyId().equals(companyId))
                .findFirst()
                .flatMap(CompanyContexts::of)
                .orElseThrow();
        CompanyContextHolder.set(owner);
        try {
            action.run();
        } finally {
            CompanyContextHolder.clear();
        }
    }

    private static BranchRequest branch(String code, String name, BranchType type, String address, String city) {
        return new BranchRequest(code, name, type, null, "+1 514 555 01" + code.length() + "0",
                address, null, city, "QC", null, "CA", null, null, null);
    }
}
