package com.webmall.bootstrap;

import com.webmall.branch.api.BranchRequest;
import com.webmall.branch.api.OperatingHoursDto;
import com.webmall.branch.domain.BranchType;
import com.webmall.branch.service.BranchService;
import com.webmall.catalog.api.CatalogDtos.ProductRequest;
import com.webmall.catalog.api.CatalogDtos.SupplierRequest;
import com.webmall.catalog.domain.UnitOfMeasure;
import com.webmall.catalog.service.ProductService;
import com.webmall.catalog.service.SupplierService;
import com.webmall.company.api.RegisterCompanyRequest;
import com.webmall.company.api.UpdateCompanyRequest;
import com.webmall.company.domain.BusinessCategory;
import com.webmall.company.domain.MerchantType;
import com.webmall.company.service.CompanyService;
import com.webmall.identity.api.AuthorizationDtos.PermissionSetRequest;
import com.webmall.identity.api.AuthorizationDtos.RoleRequest;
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
import com.webmall.inventory.api.CountDtos.*;
import com.webmall.inventory.api.InventoryDtos.*;
import com.webmall.inventory.api.TransferDtos.*;
import com.webmall.inventory.service.*;
import com.webmall.sales.api.OrderDtos.*;
import com.webmall.sales.api.PaymentDtos.RecordPaymentRequest;
import com.webmall.sales.api.ShipmentDtos.ShipLineRequest;
import com.webmall.sales.api.ShipmentDtos.ShipRequest;
import com.webmall.sales.domain.PaymentMethod;
import com.webmall.sales.service.*;
import com.webmall.shared.security.CompanyContextHolder;
import com.webmall.shared.security.CustomerContextHolder;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static com.webmall.shared.domain.RecordStatus.ACTIVE;
import static java.math.BigDecimal.valueOf;
import static java.time.temporal.ChronoUnit.DAYS;

/** Local, persistent merchant scenario. All documents are created by the normal transactional services. */
@Component
@Profile("demo & dev & !postgres & !prod & !production")
@RequiredArgsConstructor
public class MerchantDemo implements ApplicationRunner {
    private static final String OWNER = "owner@demo.webmall.test";
    private static final String[] PRODUCTS = {
            "Mountain coffee 340 g", "Cocoa powder 250 g", "Ginger tea 20 bags", "Vanilla coffee 340 g",
            "Mango nectar 1 L", "Guava juice 1 L", "Lime sparkling water 6-pack", "Hibiscus tea 20 bags",
            "Jasmine rice 2 kg", "Red beans 900 g", "Coconut oil 500 ml", "Plantain chips 150 g",
            "Wildflower honey 350 g", "Cassava crackers 200 g", "Cane sugar 1 kg", "Sea salt 250 g"
    };
    private static final int[] PRICES = {1495, 895, 650, 1595, 495, 525, 795, 695, 995, 595, 1295, 350, 1095, 450, 395, 295};
    private static final String[] SHOPPERS = {"Camille Roy", "Noah Pierre", "Maya Chen", "Jonas Paul",
            "Amara Lewis", "Émile Laurent", "Rose Joseph", "Ana Silva", "Jules Martin", "Sarah Jean",
            "Leila Louis", "Daniel Park"};

    private final CompanyService companies;
    private final CompanyUserRepository memberships;
    private final BranchService branches;
    private final RoleService roles;
    private final PermissionSetService permissions;
    private final UserService users;
    private final CustomerService customers;
    private final CustomerRepository shoppers;
    private final CustomerAddressService addresses;
    private final SupplierService suppliers;
    private final ProductService products;
    private final ReceptionService receptions;
    private final StockCountService counts;
    private final StockAdjustmentService adjustments;
    private final TransferService transfers;
    private final CustomerOrderService orders;
    private final ShipmentService shipments;
    private final PaymentService payments;
    private final CheckoutService checkout;
    private final JdbcTemplate jdbc;
    private final EntityManager em;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        String url = jdbc.execute((ConnectionCallback<String>) connection -> connection.getMetaData().getURL());
        if (!Set.of("jdbc:h2:file:./.merchant-demo/store", "jdbc:h2:mem:merchant_demo_test").contains(url)) {
            throw new IllegalStateException("Demo requires the dedicated local H2 store");
        }
        if (jdbc.queryForObject("select count(*) from company", Long.class) != 0) return;
        var registration = companies.register(new RegisterCompanyRequest("Algo Leaders Demo Inc.", "Algo Leaders",
                MerchantType.ENTERPRISE, BusinessCategory.RETAIL, "DEMO-AL-001", "DEMO-TAX-001",
                "office@algo.demo.webmall.test", "+1 514 555 0100", "CA", "CAD", "America/Toronto",
                true, true, false, "Olivia Owner", OWNER));
        Long company = registration.companyId();
        CompanyContextHolder.set(memberships.findByUserEmailIgnoreCaseOrderByIdAsc(OWNER).stream()
                .filter(m -> m.getCompanyId().equals(company)).findFirst().flatMap(CompanyContexts::of).orElseThrow());
        try {
            var c = companies.getCurrent();
            companies.updateCurrent(new UpdateCompanyRequest(c.legalName(), c.displayName(), c.businessCategory(),
                    c.registrationNumber(), c.taxId(), c.email(), c.phone(), null, c.currency(), c.timezone(),
                    false, valueOf(5), true, true, false, "algo-leaders-demo", true, false,
                    "Pantry staples and specialty drinks", c.slogan(), "Local demonstration store", null, null, null, "#fc7618", null, null, null, null, null, c.version()));
            var main = branches.list().get(0);
            branches.update(main.id(), branch(main.code(), main.name(), main.type(), "12 Market Street", main.version()));
            Long store = branches.create(branch("DT01", "Downtown Market", BranchType.RETAIL_STORE, "82 Park Avenue", null)).id();
            Long warehouse = branches.create(branch("WH01", "North Warehouse", BranchType.WAREHOUSE, "49 Depot Road", null)).id();
            team(main.id(), store, warehouse);
            List<Long> catalog = stock(List.of(main.id(), store, warehouse));
            sales(company, catalog);
            for (int i = 0; i < 6; i++) {
                var lines = List.of(new OrderLineRequest(catalog.get(i), valueOf(2)));
                var quote = checkout.quote(new QuoteRequest(store, lines));
                checkout.checkout(new CheckoutRequest(store, "counter-" + i, PaymentMethod.CASH,
                        quote.total(), quote.currency(), null, null, lines));
            }
            moveAndCount(warehouse, store, catalog);
        } finally {
            CustomerContextHolder.clear();
            CompanyContextHolder.clear();
        }
    }

    private BranchRequest branch(String code, String name, BranchType type, String street, Long version) {
        var hours = IntStream.rangeClosed(1, 7).mapToObj(day -> day == 7
                ? new OperatingHoursDto(day, true, null, null)
                : new OperatingHoursDto(day, false, LocalTime.of(8, 0), LocalTime.of(18, 0))).toList();
        return new BranchRequest(code, name, type, code.toLowerCase() + "@algo.demo.webmall.test", null,
                street, null, "Montreal", "QC", "H2X 1Y4", "CA", null, hours, version);
    }

    private void team(Long main, Long store, Long warehouse) {
        var sets = permissions.list();
        var manager = roles.create(new RoleRequest("Manager", "Store operations", ACTIVE,
                Set.of(sets.stream().filter(s -> s.name().equals("MERCHANT_MANAGER")).findFirst().orElseThrow().id()), null));
        var staff = roles.create(new RoleRequest("Staff", "Sales counter", ACTIVE,
                Set.of(sets.stream().filter(s -> s.name().equals("MERCHANT_STAFF")).findFirst().orElseThrow().id()), null));
        var audit = permissions.create(new PermissionSetRequest("STOCK_REVIEW", "Stock review", "Read stock and counts",
                ACTIVE, Set.of("COMPANY_VIEW", "BRANCH_VIEW", "PRODUCT_VIEW", "INVENTORY_VIEW", "STOCK_COUNT_VIEW"), null));
        var reviewer = roles.create(new RoleRequest("Inventory reviewer", "Warehouse audit", ACTIVE, Set.of(audit.id()), null));
        users.create(new UserRequest("manager@demo.webmall.test", "Marc Manager", null, ACTIVE,
                List.of(new Assignment(main, manager.id()), new Assignment(store, manager.id())), null));
        users.create(new UserRequest("staff@demo.webmall.test", "Sara Staff", null, ACTIVE,
                List.of(new Assignment(store, staff.id())), null));
        users.create(new UserRequest("audit@demo.webmall.test", "Sam Noel", null, ACTIVE,
                List.of(new Assignment(warehouse, reviewer.id())), null));
    }

    private List<Long> stock(List<Long> sites) {
        List<Long> ids = new ArrayList<>();
        String[] vendors = {"Summit Roasters", "Citrus Valley", "Harvest Pantry", "Island Provisions"};
        for (int group = 0; group < vendors.length; group++) {
            var vendor = suppliers.create(new SupplierRequest(vendors[group], SHOPPERS[group],
                    "vendor" + group + "@demo.webmall.test", null, (30 + group) + " Maple Lane", "Montreal",
                    "QC", "CA", null, null, ACTIVE, null));
            Long category = jdbc.queryForObject("select id from product_category where slug = ?", Long.class,
                    group < 2 ? "food-grocery-drinks" : "food-grocery-pantry");
            for (int i = group * 4; i < group * 4 + 4; i++) {
                ids.add(products.create(new ProductRequest("AL-" + (100 + i), PRODUCTS[i], null, null,
                        "DEMO-" + (100 + i), category, UnitOfMeasure.UNIT, valueOf(PRICES[i], 2), true, true, null, ACTIVE, null, null, null, null, null, null)).id());
            }
            for (int site = 0; site < sites.size(); site++) {
                var lines = new ArrayList<ReceptionLineRequest>();
                for (int i = group * 4; i < group * 4 + 4; i++) {
                    int quantity = site == 2 ? 200 : 80 + 5 * i;
                    var expiry = LocalDate.now().plusDays(i == 15 && site == 2 ? 12 : 150 + i);
                    lines.add(new ReceptionLineRequest(ids.get(i), vendor.id(), valueOf(quantity),
                            valueOf(PRICES[i] * 6 / 10, 2), "B-" + site + "-" + i, expiry));
                }
                var delivery = receptions.create(new ReceptionRequest(sites.get(site), Instant.now().minus(70 - group, DAYS),
                        vendors[group] + " opening delivery", lines, null));
                receptions.post(delivery.id());
                if (site == 2 && group == 0) {
                    receptions.create(new ReceptionRequest(sites.get(site), Instant.now(), "Awaiting dock inspection",
                            List.of(new ReceptionLineRequest(ids.get(0), vendor.id(), valueOf(30), valueOf(875, 2),
                                    "RESTOCK-1", LocalDate.now().plusDays(210))), null));
                }
            }
        }
        return ids;
    }

    private void sales(Long company, List<Long> catalog) {
        for (int customer = 0; customer < SHOPPERS.length; customer++) {
            String email = customer == 0 ? "customer@demo.webmall.test" : "buyer" + customer + "@demo.webmall.test";
            customers.register(new RegisterCustomerRequest(email, SHOPPERS[customer], null));
            CustomerContextHolder.set(shoppers.findByUserEmailIgnoreCase(email).flatMap(CustomerContexts::of).orElseThrow());
            try {
                var home = addresses.create(new AddressRequest("Home", SHOPPERS[customer], null,
                        (110 + customer) + " Cedar Street", null, "Montreal", "QC", "H2X 1Y4", "CA", true, null, null));
                for (int visit = 0; visit < 5; visit++) {
                    int index = visit * SHOPPERS.length + customer;
                    Long first = catalog.get(index % catalog.size());
                    Long second = catalog.get((index + 5) % catalog.size());
                    var lines = List.of(new OrderLineRequest(first, valueOf(2 + index % 3)),
                            new OrderLineRequest(second, BigDecimal.ONE));
                    var sale = orders.place(new PlaceOrderRequest(company, home.id(), "demo-" + index, null, lines)).order();
                    if (index % 13 == 0) {
                        orders.cancel(sale.id());
                    } else {
                        fulfill(sale, first, index);
                    }
                    dateSale(sale.id(), index);
                }
            } finally {
                CustomerContextHolder.clear();
            }
        }
    }

    private void fulfill(CustomerOrderView sale, Long first, int index) {
        boolean open = index >= 54;
        if (index == 55) {
            var mistaken = payments.record(sale.id(), new RecordPaymentRequest(PaymentMethod.CASH, sale.total(),
                    "Incorrect tender", "mistake"));
            payments.voidPayment(mistaken.payment().id());
        }
        if (index != 56) {
            BigDecimal amount = open && index % 2 == 0 ? valueOf(5) : sale.total();
            var method = index % 3 == 0 ? PaymentMethod.BANK_TRANSFER : PaymentMethod.CARD;
            payments.record(sale.id(), new RecordPaymentRequest(method, amount, null, "receipt-" + index));
        }
        if (index == 56 || index == 59) return;
        var partial = index == 54 || index == 58;
        var shipment = shipments.ship(sale.id(), new ShipRequest("dispatch-" + index, "Demo Parcel",
                "DP-" + (10000 + index), null, partial ? List.of(new ShipLineRequest(first, BigDecimal.ONE)) : null));
        if (!open) shipments.deliver(shipment.shipment().id());
    }

    // The normal services timestamp at submission. Move only these new demo documents into their reporting periods.
    private void dateSale(Long id, int index) {
        em.flush();
        Instant placed = Instant.now().minus(59 - index, DAYS).minusSeconds(14400);
        jdbc.update("update sales_order set placed_at=?, cancelled_at=case when cancelled_at is null then null else ? end where id=?",
                placed, placed.plusSeconds(300), id);
        jdbc.update("update payment set received_at=?, voided_at=case when voided_at is null then null else ? end where order_id=?",
                placed.plusSeconds(600), placed.plusSeconds(900), id);
        jdbc.update("update shipment set shipped_at=?, delivered_at=case when delivered_at is null then null else ? end where order_id=?",
                placed.plusSeconds(3600), placed.plusSeconds(90000), id);
        em.clear();
    }

    private void moveAndCount(Long warehouse, Long store, List<Long> catalog) {
        for (int i = 0; i < 3; i++) {
            var transfer = transfers.dispatch(new TransferRequest(warehouse, store, "Store replenishment",
                    List.of(new TransferLineRequest(catalog.get(i), valueOf(20)),
                            new TransferLineRequest(catalog.get(i + 4), valueOf(12)))));
            if (i == 0) transfers.receive(transfer.id());
            if (i == 1) transfers.cancel(transfer.id());
        }
        var count = counts.start(new StartCountRequest(warehouse, "Cycle count after dispatch"));
        counts.record(count.id(), new RecordCountRequest(List.of(
                new CountedItemRequest(catalog.get(8), valueOf(190), null),
                new CountedItemRequest(catalog.get(9), valueOf(203), null),
                new CountedItemRequest(catalog.get(10), valueOf(200), null))));
        adjustments.balance(count.id());
    }
}
