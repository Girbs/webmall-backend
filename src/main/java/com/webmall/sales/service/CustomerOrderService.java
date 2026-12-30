package com.webmall.sales.service;

import com.webmall.catalog.domain.Product;
import com.webmall.sales.web.GuestCheckoutController.*;
import com.webmall.identity.service.Acquisition;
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
 * What a shopper does with orders: place one with a company, follow it, cancel it. Only opted-in pickup locations can be selected.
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
    private final com.webmall.rewards.RewardService rewards;
    private final Acquisition acquisition;
    private final OrderActivity activity;

    public record Placed(CustomerOrderView order, boolean created) {
    }

    private final SellerOrderMail notifications;
    private final SalesOrderRepository orders;
    private final OrderCanceller canceller;
    private final ProductLookup products;
    private final CompanyLookup companies;
    private final CustomerLookup customerLookup;
    private final BranchLookup branchLookup;
    private final OrderAssembly assembly;
    private final CustomerAccessPolicy accessPolicy;

    public CustomerOrderService(com.webmall.rewards.RewardService rewards, Acquisition acquisition, SalesOrderRepository orders, OrderCanceller canceller, ProductLookup products,
                                CompanyLookup companies, CustomerLookup customerLookup, BranchLookup branchLookup,
                                OrderAssembly assembly,
                                CustomerAccessPolicy accessPolicy, SellerOrderMail notifications, OrderActivity activity) {
        this.rewards=rewards;
        this.acquisition=acquisition;
        this.activity=activity;
        this.notifications = notifications;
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
        return place(request,null,null,java.math.BigDecimal.ZERO,false);
    }

    private Placed place(PlaceOrderRequest request,String group,Long pickup,java.math.BigDecimal discount,boolean hasCoupon) {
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
                var prior=earlier.get();
                var quantities = new java.util.HashMap<Long, java.math.BigDecimal>();
                prior.getLines().forEach(line -> quantities.merge(line.getProductId(), line.getQuantity(), java.math.BigDecimal::add));
                request.lines().forEach(line -> quantities.merge(line.productId(), line.quantity().negate(), java.math.BigDecimal::add));
                if (quantities.values().stream().anyMatch(value -> value.signum()!=0)
                        || !java.util.Objects.equals(prior.getCustomerAddressId(),request.addressId())
                        || !java.util.Objects.equals(pickup,prior.getPickupLocation()==null?null:prior.getBranchId())
                        || (group==null)!=(prior.getGroupReference()==null))
                    throw new BusinessRuleException("Checkout details changed. Check your order history.");
                return new Placed(view(prior), false);
            }
        }

        SalesOrder order = prepare(request,ctx,clientReference,false,pickup);
        if(discount.compareTo(order.getTotal())>0) throw new BusinessRuleException("Check updated prices.");
        if(hasCoupon && order.getRewardAllocations().stream().anyMatch(a->!a.reward().combinable()))
            throw new BusinessRuleException("This promotion cannot be combined with coupons.");
        order.setTotal(order.getTotal().subtract(discount));
        return persist(order,group);
    }

    private Placed persist(SalesOrder order,String group) {
        if(group!=null) {
            order.setGroupReference(group);
            order.setStage("PENDING");
            activity.deadline(order,activity.response);
        }
        orders.saveAndFlush(order);
        rewards.record(order);
        activity.record(order,"PLACED",null,true,false);
        notifications.enqueue(order.getId());
        return new Placed(view(order), true);
    }

    private SalesOrder prepare(PlaceOrderRequest request, CustomerContext ctx, String clientReference, boolean preview,Long pickup) {
        // A quote builds the order without a customer, so the team check cannot rely on the customer id below.
        if(preview) customerLookup.requireNotTeamOf(ctx.customerId(),request.companyId());
        return prepare(request,preview ? null : ctx.customerId(),clientReference,pickup,
                customerLookup.activeAddress(ctx.customerId(),request.addressId()));
    }

    private SalesOrder prepare(PlaceOrderRequest request, Long customerId, String clientReference, Long pickup, AddressSnapshot address) {
        CompanyView company = companies.getView(request.companyId());
        if (company.status() != CompanyStatus.ACTIVE || !company.sellsOnline() || !companies.licensed(company.id(), "COMMERCE")) {
            throw new BusinessRuleException(company.displayName() + " is not taking online orders");
        }
        customerLookup.requireNotTeamOf(customerId, company.id());

        // A quote includes the delivery address, but never allocates an order number or writes stock.
        var location=pickup==null?null:activity.locations(company.id()).stream()
                .filter(p->p.branchId()==pickup).findFirst()
                .orElseThrow(()->new BusinessRuleException("This pickup location is unavailable."));
        var order=assembly.prepare(company, pickup==null ? branchLookup.activeBranchIdsDefaultFirst(company.id()) : List.of(pickup),
                request.lines(), customerId,
                address, request.notes(), clientReference);
        rewards.apply(order,company);
        if(location!=null) order.setPickupLocation(location.location());
        return order;
    }

    private PlaceOrderRequest request(Basket basket, String reference) {
        return new PlaceOrderRequest(companies.storefrontId(basket.merchant()), basket.addressId(), reference, null, basket.lines());
    }

    @Transactional
    public Quote quote(Basket basket) {
        var ctx = accessPolicy.require(Permission.ORDER_PLACE);
        var order = prepare(request(basket, null), ctx, null, true,basket.pickupBranch());
        return pricing(order);
    }

    private Quote pricing(SalesOrder order) {
        var breakdown=new java.util.LinkedHashMap<String,java.math.BigDecimal>();
        for(var a:order.getRewardAllocations()) {
            var r=a.reward();
            breakdown.merge(r.ownerType()+" · "+r.name(),a.amount(),java.math.BigDecimal::add);
        }
        return new Quote(order.getCurrency(),order.getSubtotal(),order.getTaxTotal(),order.getTotal(),
                order.isPricesIncludeTax(),breakdown,
                order.getRewardAllocations().stream().allMatch(a->a.reward().combinable()));
    }

    @Transactional
    public CustomerOrderView confirm(Confirmation confirmation) {
        accessPolicy.require(Permission.ORDER_PLACE);
        return confirm(confirmation,java.util.UUID.randomUUID().toString());
    }

    private CustomerOrderView confirm(Confirmation confirmation,String group) {
        return discounted(confirmation,group,java.math.BigDecimal.ZERO,false);
    }

    CustomerOrderView discounted(Confirmation confirmation,String group,java.math.BigDecimal discount,boolean hasCoupon) {
        var result = place(request(confirmation.basket(), confirmation.clientReference()),group,confirmation.basket().pickupBranch(),discount,hasCoupon).order();
        if (!result.currency().equals(confirmation.currency()) || result.total().add(discount).compareTo(confirmation.total()) != 0) {
            throw new BusinessRuleException("Prices have changed. Review the updated order before placing it.");
        }
        return result;
    }

    @Transactional
    public List<CustomerOrderView> confirmGroup(List<Confirmation> requests) {
        var ctx = accessPolicy.require(Permission.ORDER_PLACE);
        customerLookup.lockForOrdering(ctx.customerId());
        // Lock inventory in consistent company order even when bags were assembled differently.
        var sellers = new java.util.TreeMap<Long, Confirmation>();
        var keys = new java.util.HashSet<String>();
        var address = requests.get(0).basket().addressId();
        int reused = 0;
        for (var entry : requests) {
            var basket = entry.basket();
            Long company = companies.storefrontId(basket.merchant());
            String key = entry.clientReference().trim();
            if (!address.equals(basket.addressId()) || sellers.put(company, entry) != null || !keys.add(key))
                throw new BusinessRuleException("Review the sellers and delivery address before placing orders.");
            if (orders.findByCustomerIdAndClientReference(ctx.customerId(), key).isPresent()) reused++;
        }
        if (reused != 0 && reused != requests.size())
            throw new BusinessRuleException("Some orders already exist. Check your order history.");
        String group=java.util.UUID.randomUUID().toString();
        var placed=sellers.values().stream().map(entry->confirm(entry,group)).toList();
        if (placed.stream().map(o->o.progress().groupReference()).distinct().count()!=1)
            throw new BusinessRuleException("These orders belong to different checkouts.");
        return placed;
    }

    public List<OrderActivity.Pickup> pickupLocations(String merchant) {
        return activity.locations(companies.storefrontId(merchant));
    }

    private AddressSnapshot snapshot(Contact c) {
        return new AddressSnapshot(null,c.name(),c.phone(),c.addressLine1(),c.addressLine2(),c.city(),c.region(),c.postalCode(),c.country());
    }

    @Transactional
    public Quote guestQuote(Preview data) {
        customerLookup.requireNotTeamOf(data.contact().email(),companies.storefrontId(data.basket().merchant()));
        var o=prepare(request(data.basket(),null),null,null,data.basket().pickupBranch(),snapshot(data.contact()));
        return pricing(o);
    }

    @Transactional
    public void guestConfirm(Purchase purchase) {
        var c=purchase.contact();
        var buyer=guestBuyer(c,purchase.key(),purchase.orders(),true);
        if(buyer==null) return;
        var sellers=new java.util.TreeMap<Long,Confirmation>();
        for(var entry:purchase.orders()) {
            if(sellers.put(companies.storefrontId(entry.basket().merchant()),entry)!=null)
                throw new BusinessRuleException("Duplicate seller.");
        }
        String group=java.util.UUID.randomUUID().toString();
        for(var entry:sellers.values()) guestPlace(entry,group,buyer,c,java.math.BigDecimal.ZERO);
    }

    Long guestBuyer(Contact contact,String key,List<Confirmation> orders,boolean confirm) {
        if(!confirm) return null;
        String fingerprint=key+"|"+contact+"|"+orders;
        if(acquisition.repeated(fingerprint)) return null;
        return acquisition.create(new Acquisition.Buyer(contact.email(),contact.name(),contact.consent(),
                contact.referral(),null),null,null,fingerprint).getId();
    }

    CustomerOrderView guestPlace(Confirmation entry,String group,long buyer,Contact contact,java.math.BigDecimal discount) {
        var basket=entry.basket();
        var o=prepare(request(basket,entry.clientReference()),buyer,entry.clientReference(),basket.pickupBranch(),snapshot(contact));
        if(!o.getCurrency().equals(entry.currency()) || o.getTotal().compareTo(entry.total())!=0)
            throw new BusinessRuleException("Prices changed. Review your bag.");
        if(discount.signum()>0 && o.getRewardAllocations().stream().anyMatch(a->!a.reward().combinable()))
            throw new BusinessRuleException("This promotion cannot be combined with coupons.");
        o.setTotal(o.getTotal().subtract(discount));
        return persist(o,group).order();
    }

    @Transactional(readOnly=true)
    public List<CustomerOrderView> track(String token) {
        return views(orders.findByCustomerIdOrderByIdDesc(acquisition.track(token).getId()));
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

