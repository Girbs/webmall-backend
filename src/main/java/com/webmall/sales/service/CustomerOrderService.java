package com.webmall.sales.service;

import com.webmall.catalog.domain.Product;
import com.webmall.catalog.service.ProductLookup;
import com.webmall.branch.api.BranchLookup;
import com.webmall.company.api.CompanyLookup;
import com.webmall.company.api.CompanyView;
import com.webmall.company.domain.CompanyStatus;
import com.webmall.identity.api.CustomerLookup;
import com.webmall.identity.api.CustomerLookup.AddressSnapshot;
import com.webmall.sales.api.OrderDtos.Basket;
import com.webmall.sales.api.OrderDtos.Confirmation;
import com.webmall.sales.api.OrderDtos.Quote;
import com.webmall.sales.api.OrderDtos.CustomerOrderView;
import com.webmall.sales.api.OrderDtos.PlaceOrderRequest;
import com.webmall.sales.domain.OrderLine;
import com.webmall.sales.domain.SalesOrder;
import com.webmall.sales.repository.SalesOrderRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.CustomerAccessPolicy;
import com.webmall.shared.security.CustomerContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

    private final SalesOrderRepository orders;
    private final OrderCanceller canceller;
    private final ProductLookup products;
    private final CompanyLookup companies;
    private final CustomerLookup customerLookup;
    private final BranchLookup branchLookup;
    private final OrderAssembly assembly;
    private final CustomerAccessPolicy accessPolicy;

    public CustomerOrderService(SalesOrderRepository orders, OrderCanceller canceller, ProductLookup products,
                                CompanyLookup companies, CustomerLookup customerLookup, BranchLookup branchLookup,
                                OrderAssembly assembly,
                                CustomerAccessPolicy accessPolicy) {
        this.orders = orders;
        this.canceller = canceller;
        this.products = products;
        this.companies = companies;
        this.customerLookup = customerLookup;
        this.branchLookup = branchLookup;
        this.assembly = assembly;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<CustomerOrderView> list() {
        CustomerContext ctx = accessPolicy.require(Permission.ORDER_PLACE);
        return views(orders.findByCustomerIdOrderByIdDesc(ctx.customerId()));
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

        SalesOrder order = prepare(request, ctx, clientReference, false);
        return new Placed(view(orders.saveAndFlush(order)), true);
    }

    private SalesOrder prepare(PlaceOrderRequest request, CustomerContext ctx, String clientReference, boolean preview) {
        CompanyView company = companies.getView(request.companyId());
        if (company.status() != CompanyStatus.ACTIVE || !company.sellsOnline() || !company.storefrontPublished()) {
            throw new BusinessRuleException(company.displayName() + " is not taking online orders");
        }
        AddressSnapshot address = customerLookup.activeAddress(ctx.customerId(), request.addressId());
        // A quote includes the delivery address, but never allocates an order number or writes stock.
        return assembly.prepare(company, branchLookup.activeBranchIdsDefaultFirst(company.id()),
                request.lines(), preview ? null : ctx.customerId(),
                address, request.notes(), clientReference);
    }

    private PlaceOrderRequest request(Basket basket, String reference) {
        return new PlaceOrderRequest(companies.storefrontId(basket.merchant()), basket.addressId(), reference, null, basket.lines());
    }

    @Transactional
    public Quote quote(Basket basket) {
        var ctx = accessPolicy.require(Permission.ORDER_PLACE);
        var order = prepare(request(basket, null), ctx, null, true);
        return new Quote(order.getCurrency(), order.getSubtotal(), order.getTaxTotal(), order.getTotal(), order.isPricesIncludeTax());
    }

    @Transactional
    public CustomerOrderView confirm(Confirmation confirmation) {
        accessPolicy.require(Permission.ORDER_PLACE);
        var result = place(request(confirmation.basket(), confirmation.clientReference())).order();
        if (!result.currency().equals(confirmation.currency()) || result.total().compareTo(confirmation.total()) != 0) {
            throw new BusinessRuleException("Prices have changed. Review the updated order before placing it.");
        }
        return result;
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

