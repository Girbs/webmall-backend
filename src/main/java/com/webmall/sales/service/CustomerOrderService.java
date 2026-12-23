package com.webmall.sales.service;

import com.webmall.catalog.domain.Product;
import com.webmall.catalog.service.ProductLookup;
import com.webmall.branch.api.BranchLookup;
import com.webmall.company.api.CompanyLookup;
import com.webmall.company.api.CompanyView;
import com.webmall.company.domain.CompanyStatus;
import com.webmall.identity.api.CustomerLookup;
import com.webmall.identity.api.CustomerLookup.AddressSnapshot;
import com.webmall.inventory.domain.ReceptionLine;
import com.webmall.inventory.service.BranchStockGuard;
import com.webmall.inventory.service.LotBalance;
import com.webmall.inventory.service.Quantities;
import com.webmall.inventory.service.StockLedger;
import com.webmall.sales.api.OrderDtos.CustomerOrderView;
import com.webmall.sales.api.OrderDtos.OrderLineRequest;
import com.webmall.sales.api.OrderDtos.PlaceOrderRequest;
import com.webmall.sales.domain.OrderLine;
import com.webmall.sales.domain.SalesOrder;
import com.webmall.sales.repository.SalesOrderRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.CustomerAccessPolicy;
import com.webmall.shared.security.CustomerContext;
import com.webmall.shared.security.Permission;
import com.webmall.shared.sequence.DocumentNumbers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * What a shopper does with orders: place one with a company, follow it, cancel it. The shopper never names a branch.
 * The system offers the order to the company's active branches in a fixed order (headquarters first, then by id) and
 * takes the stock, oldest lots first, from the first branch that can supply every line. Branches being counted are
 * skipped. Stock is reserved in the same transaction, under the row locks every stock movement uses, so two orders can
 * never take the same units, and a refused order writes nothing.
 *
 * Placing is idempotent through the shopper's {@code clientReference}: the same key again returns the order already
 * placed. Lock order: the customer, then the branch (shared), then the lots, then the document counter.
 */
@Service
public class CustomerOrderService {

    public record Placed(CustomerOrderView order, boolean created) {
    }

    private static final String PREFIX = "ORD";
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private record Allocation(Long productId, ReceptionLine lot, BigDecimal quantity) {
    }

    private final SalesOrderRepository orders;
    private final OrderCanceller canceller;
    private final ProductLookup products;
    private final CompanyLookup companies;
    private final CustomerLookup customerLookup;
    private final BranchLookup branchLookup;
    private final BranchStockGuard guard;
    private final StockLedger ledger;
    private final DocumentNumbers numbers;
    private final CustomerAccessPolicy accessPolicy;

    public CustomerOrderService(SalesOrderRepository orders, OrderCanceller canceller, ProductLookup products,
                                CompanyLookup companies, CustomerLookup customerLookup, BranchLookup branchLookup,
                                BranchStockGuard guard, StockLedger ledger, DocumentNumbers numbers,
                                CustomerAccessPolicy accessPolicy) {
        this.orders = orders;
        this.canceller = canceller;
        this.products = products;
        this.companies = companies;
        this.customerLookup = customerLookup;
        this.branchLookup = branchLookup;
        this.guard = guard;
        this.ledger = ledger;
        this.numbers = numbers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<CustomerOrderView> list() {
        CustomerContext ctx = accessPolicy.require(Permission.ORDER_PLACE);
        return orders.findByCustomerIdOrderByIdDesc(ctx.customerId()).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public CustomerOrderView get(Long id) {
        CustomerContext ctx = accessPolicy.require(Permission.ORDER_PLACE);
        return view(orders.findByIdAndCustomerId(id, ctx.customerId()).orElseThrow(() -> new NotFoundException("Order", id)));
    }

    @Transactional
    public CustomerOrderView cancel(Long id) {
        CustomerContext ctx = accessPolicy.require(Permission.ORDER_PLACE);
        SalesOrder order = orders.findForUpdateOfCustomer(id, ctx.customerId())
                .orElseThrow(() -> new NotFoundException("Order", id));
        return view(canceller.cancel(order));
    }

    /**
     * Places an order, or returns the one already placed under the same {@code clientReference}. Locks the customer
     * first, so two copies of the same request cannot both pass the "already placed?" check.
     */
    @Transactional
    public Placed place(PlaceOrderRequest request) {
        CustomerContext ctx = accessPolicy.require(Permission.ORDER_PLACE);
        customerLookup.lockForOrdering(ctx.customerId());
        String clientReference = request.clientReference() == null || request.clientReference().isBlank()
                ? null : request.clientReference().trim();
        if (clientReference != null) {
            Optional<SalesOrder> earlier = orders.findByCustomerIdAndClientReference(ctx.customerId(), clientReference);
            if (earlier.isPresent()) {
                if (!earlier.get().getCompanyId().equals(request.companyId())) {
                    throw new BusinessRuleException("This client reference was already used for another order");
                }
                return new Placed(view(earlier.get()), false);
            }
        }

        CompanyView company = companies.getView(request.companyId());
        if (company.status() != CompanyStatus.ACTIVE || !company.sellsOnline()) {
            throw new BusinessRuleException(company.displayName() + " is not taking online orders");
        }
        AddressSnapshot address = customerLookup.activeAddress(ctx.customerId(), request.addressId());
        Map<Long, Product> catalogue = products.byIds(company.id(),
                request.lines().stream().map(OrderLineRequest::productId).toList());
        Map<Long, BigDecimal> wanted = new TreeMap<>();
        for (OrderLineRequest line : request.lines()) {
            Product product = catalogue.get(line.productId());
            if (product == null) {
                throw new NotFoundException("Product", line.productId());
            }
            if (!product.isActive()) {
                throw new BusinessRuleException(product.getName() + " is not available");
            }
            if (product.getSalePrice().signum() <= 0) {
                throw new BusinessRuleException(product.getName() + " has no sale price and cannot be ordered");
            }
            wanted.merge(product.getId(), Quantities.forProduct(product, line.quantity()), BigDecimal::add);
        }

        for (Long candidate : branchLookup.activeBranchIdsDefaultFirst(company.id())) {
            Optional<List<Allocation>> found = tryBranch(company.id(), candidate, wanted);
            if (found.isPresent()) {
                SalesOrder order = assemble(ctx, company, candidate, found.get(), address, catalogue, request,
                        clientReference);
                return new Placed(view(orders.saveAndFlush(order)), true);
            }
        }
        throw new BusinessRuleException(company.displayName() + " cannot supply every item of this order right now");
    }


    /** Builds the order: prices and tax mode are copied from the catalogue and the company, never recomputed later. */
    private SalesOrder assemble(CustomerContext ctx, CompanyView company, Long branchId, List<Allocation> allocations,
                                AddressSnapshot address, Map<Long, Product> catalogue, PlaceOrderRequest request,
                                String clientReference) {
        SalesOrder order = new SalesOrder();
        order.setCompanyId(company.id());
        order.setBranchId(branchId);
        order.setCustomerId(ctx.customerId());
        order.setClientReference(clientReference);
        order.setCurrency(company.currency());
        order.setPricesIncludeTax(company.pricesIncludeTax());
        order.setTaxRate(company.defaultTaxRate());
        order.setCustomerAddressId(address.id());
        order.setShipRecipient(address.recipientName());
        order.setShipPhone(address.phone());
        order.setShipLine1(address.addressLine1());
        order.setShipLine2(address.addressLine2());
        order.setShipCity(address.city());
        order.setShipRegion(address.region());
        order.setShipPostalCode(address.postalCode());
        order.setShipCountry(address.country());
        order.setNotes(request.notes() == null || request.notes().isBlank() ? null : request.notes().trim());
        order.setPlacedAt(Instant.now());

        BigDecimal subtotal = BigDecimal.ZERO;
        for (Allocation a : allocations) {
            BigDecimal price = catalogue.get(a.productId()).getSalePrice().setScale(Quantities.SCALE, RoundingMode.HALF_UP);
            OrderLine line = new OrderLine();
            line.setCompanyId(company.id());
            line.setBranchId(branchId);
            line.setProductId(a.productId());
            line.setStockId(a.lot().getId());
            line.setQuantity(a.quantity());
            line.setUnitPrice(price);
            line.setUnitCost(a.lot().getUnitCost());
            line.setLineTotal(a.quantity().multiply(price).setScale(Quantities.SCALE, RoundingMode.HALF_UP));
            order.addLine(line);
            subtotal = subtotal.add(line.getLineTotal());
        }
        // the subtotal is the lines as priced; the tax is the part of it (prices include tax) or is added on top
        BigDecimal rate = company.defaultTaxRate();
        BigDecimal tax = company.pricesIncludeTax()
                ? subtotal.subtract(subtotal.divide(BigDecimal.ONE.add(rate.divide(HUNDRED)), Quantities.SCALE + 4,
                        RoundingMode.HALF_UP)).setScale(Quantities.SCALE, RoundingMode.HALF_UP)
                : subtotal.multiply(rate).divide(HUNDRED, Quantities.SCALE, RoundingMode.HALF_UP);
        order.setSubtotal(subtotal);
        order.setTaxTotal(tax);
        order.setTotal(company.pricesIncludeTax() ? subtotal : subtotal.add(tax));
        order.setReference(numbers.next(company.id(), PREFIX));
        return order;
    }

    /**
     * Tries to take every wanted product from one branch, oldest lots first. Answers empty, having written nothing,
     * when the branch is being counted or cannot supply it all. Products are locked in ascending id order.
     */
    private Optional<List<Allocation>> tryBranch(Long companyId, Long branchId, Map<Long, BigDecimal> wanted) {
        if (!guard.tryEnter(companyId, branchId)) {
            return Optional.empty();
        }
        List<Allocation> taken = new ArrayList<>();
        for (Map.Entry<Long, BigDecimal> entry : wanted.entrySet()) {
            BigDecimal remaining = entry.getValue();
            for (LotBalance balance : ledger.lockAndBalance(companyId, branchId, entry.getKey())) {
                if (remaining.signum() == 0) {
                    break;
                }
                if (balance.isEmpty()) {
                    continue;
                }
                BigDecimal take = balance.onHand().min(remaining);
                taken.add(new Allocation(entry.getKey(), balance.lot(), take));
                remaining = remaining.subtract(take);
            }
            if (remaining.signum() > 0) {
                return Optional.empty();
            }
        }
        return Optional.of(taken);
    }

    private CustomerOrderView view(SalesOrder order) {
        return views(List.of(order)).get(0);
    }

    /** Company name and product details are read once per company, not once per order. */
    private List<CustomerOrderView> views(List<SalesOrder> found) {
        Map<Long, String> names = new HashMap<>();
        Map<Long, Map<Long, Product>> catalogues = new HashMap<>();
        for (SalesOrder order : found) {
            names.computeIfAbsent(order.getCompanyId(), id -> companies.getView(id).displayName());
            catalogues.computeIfAbsent(order.getCompanyId(), id -> products.byIds(id, found.stream()
                    .filter(o -> o.getCompanyId().equals(id)).flatMap(o -> o.getLines().stream())
                    .map(OrderLine::getProductId).collect(Collectors.toSet())));
        }
        return found.stream().map(o -> OrderViews.forCustomer(o, names.get(o.getCompanyId()),
                catalogues.get(o.getCompanyId()))).toList();
    }
}

