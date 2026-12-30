package com.webmall.sales.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.webmall.branch.api.BranchLookup;
import com.webmall.company.api.CompanyLookup;
import com.webmall.company.api.SaleAmounts;
import com.webmall.sales.domain.*;
import com.webmall.sales.repository.PaymentRepository;
import com.webmall.sales.repository.SalesOrderRepository;
import com.webmall.shared.exception.*;
import com.webmall.shared.security.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import static com.webmall.shared.security.Permission.*;

@RestController
@RequestMapping("/webmall/api/v1")
@RequiredArgsConstructor
@Transactional
public class ServiceOrders {
    private final JdbcClient db;
    private final com.webmall.rewards.RewardService campaigns;
    private final com.webmall.catalog.service.ProductLookup products;
    private final AccessPolicy staff;
    private final CustomerAccessPolicy customers;
    private final com.webmall.identity.api.CustomerLookup customerLookup;
    private final CompanyLookup companies;
    private final BranchLookup branches;
    private final SalesOrderRepository orders;
    private final PaymentRepository payments;
    private final OrderAssembly assembly;
    private final OrderActivity activity;
    private final OrderCanceller canceller;
    private final ObjectMapper json;
    private final ResourceCalendar calendar;

    public record Inquiry(java.util.UUID requestKey, Long serviceId, @NotBlank @Size(max=80) String slug, @NotBlank @Size(max=1000) String description) {}
    public record Item(boolean physical, @PositiveOrZero long variantId, @NotBlank @Size(max=500) String description,
                       @NotNull @Positive @Digits(integer=6,fraction=2) BigDecimal quantity,
                       @NotNull @Positive @Digits(integer=8,fraction=2) BigDecimal price) {}
    public record Proposal(int revision, @Valid ResourceCalendar.Slot slot, @NotEmpty @Size(max=20) List<@Valid @NotNull Item> items,
                           @NotBlank @Size(max=2000) String terms, @NotNull @Future Instant validUntil,
                           @NotNull @PositiveOrZero @Digits(integer=14,fraction=2) BigDecimal deposit) {}
    public record Decision(int revision, boolean accept) {}
    record CatalogItem(long id, String type) {}
    record Snapshot(String number, Instant issued, String currency, Proposal proposal, SaleAmounts amounts) {}

    private static void check(boolean ok,String message) {
        if (!ok) throw new BusinessRuleException(message);
    }

    @PostMapping("/customers/me/orders/request")
    public Long request(@Valid @RequestBody Inquiry data) {
        var buyer = customers.require(ORDER_PLACE);
        var companyId = db.sql("select c.id from company c where c.storefront_slug=? and " + CompanyLookup.REQUESTS + " and "
                + CompanyLookup.DIRECTORY).param(data.slug()).query(Long.class).optional()
                .orElseThrow(() -> new BusinessRuleException("Business unavailable"));
        check(companies.acceptsRequests(companyId),"Services unavailable");
        String notes=data.description().trim();
        if (data.serviceId()!=null) {
            check(companies.licensed(companyId,"SERVICES"),"Service unavailable");
            String name=db.sql("""
                select name from product where id=? and company_id=? and online and not internal_service
                and status='ACTIVE' and product_type='SERVICE' and (not booking_required or
                    exists(select 1 from company_feature f where f.company_id=? and f.code='SCHEDULING'))
                """).params(data.serviceId(),companyId,companyId).query(String.class).optional()
                    .orElseThrow(()->new BusinessRuleException("Service unavailable"));
            notes=name+" · "+notes;
            check(notes.length()<=1000,"Shorten the service request");
        }
        String reference=data.requestKey()==null ? null : "service-"+data.requestKey();
        if (reference!=null) {
            customerLookup.lockForOrdering(buyer.customerId());
            var prior=orders.findByCustomerIdAndClientReference(buyer.customerId(),reference);
            if (prior.isPresent()) {
                var existing=prior.get();
                check(existing.getCompanyId().equals(companyId) && !"SALE".equals(existing.getOrderType())
                        && notes.equals(existing.getNotes()),"Request identifier already used");
                return existing.getId();
            }
        }
        var order = newOrder(companyId,buyer.customerId());
        order.setClientReference(reference);
        order.setOrderType("SERVICE");
        order.setStage("REQUESTED");
        order.setNotes(notes);
        orders.saveAndFlush(order);
        if (data.serviceId()!=null) db.sql("update sales_order set requested_service_id=? where id=?")
                .params(data.serviceId(),order.getId()).update();
        activity.record(order,"REQUESTED",order.getNotes(),false,true);
        return order.getId();
    }

    public record Rating(@Min(1) @Max(5) int stars) {}

    @PostMapping("/customers/me/orders/{id}/rating")
    public void rate(@PathVariable long id,@Valid @RequestBody Rating rating) {
        long customer=customers.require(ORDER_PLACE).customerId();
        check(db.sql("""
            update sales_order set business_rating=? where id=? and customer_id=?
            and stage in ('DELIVERED','COMPLETED') and status<>'CANCELLED'
            """).params(rating.stars(),id,customer).update()==1,"A fulfilled order is required");
    }

    @GetMapping("/marketplace/sellers/{slug}/ratings")
    public List<Rating> ratings(@PathVariable String slug) {
        return db.sql("""
            select o.business_rating from sales_order o join company c on c.id=o.company_id
            where o.business_rating is not null and o.stage in ('DELIVERED','COMPLETED') and o.status<>'CANCELLED'
            and c.storefront_slug=? and c.storefront_published and """+" "+CompanyLookup.DIRECTORY+
            " order by o.id desc limit 100").param(slug).query((r,i)->new Rating(r.getInt(1))).list();
    }

    private SalesOrder newOrder(long companyId, long customerId) {
        customerLookup.requireNotTeamOf(customerId, companyId);
        var company = companies.getView(companyId);
        var branch = branches.activeBranchIdsDefaultFirst(companyId).stream().findFirst()
                .orElseThrow(() -> new BusinessRuleException("No active location"));
        var order = new SalesOrder();
        order.setCompanyId(companyId);
        order.setCustomerId(customerId);
        order.setBranchId(branch);
        order.setCurrency(company.currency());
        order.setPricesIncludeTax(company.pricesIncludeTax());
        order.setTaxRate(company.defaultTaxRate());
        order.setPlacedAt(Instant.now());
        order.setSubtotal(BigDecimal.ZERO);
        order.setTaxTotal(BigDecimal.ZERO);
        order.setTotal(BigDecimal.ZERO);
        assembly.assignReference(order);
        return order;
    }

    public record Purchase(@NotNull java.util.UUID requestKey, @NotNull @Positive BigDecimal price,
                           @NotBlank String currency) {}

    @PostMapping("/customers/me/services/{id}/purchase")
    public long purchase(@PathVariable long id,@Valid @RequestBody Purchase purchase) {
        long customer=customers.require(ORDER_PLACE).customerId();
        customerLookup.lockForOrdering(customer);
        String reference="fixed-"+id+"-"+purchase.requestKey().toString().replace("-","");
        var prior=orders.findByCustomerIdAndClientReference(customer,reference);
        if (prior.isPresent()) return prior.get().getId();
        var company=db.sql("""
            select p.company_id from product p join company c on c.id=p.company_id
            join product_variant v on v.product_id=p.id and v.id=p.id
            where p.id=? and p.product_type='SERVICE' and p.status='ACTIVE' and p.online and v.active
              and not p.internal_service and not p.varied and not p.booking_required and p.pricing_model='FIXED'
              and p.sale_price=? and c.currency=? and c.storefront_published and c.offers_services
              and exists(select 1 from company_feature f where f.company_id=c.id and f.code='SERVICES')
              and """+" "+CompanyLookup.DIRECTORY+" for update")
            .params(id,purchase.price(),purchase.currency()).query(Long.class).optional()
            .orElseThrow(()->new BusinessRuleException("Service or price changed. Refresh before ordering."));
        String name=db.sql("select name from product where id=?").param(id).query(String.class).single();
        return nonStockOrder(company,customer,name,purchase.price(),id,reference,null);
    }

    long ticketOrder(long eventId,long companyId, long customerId, String description, BigDecimal price) {
        return nonStockOrder(companyId,customerId,description,price,products.directService(companyId),null,eventId);
    }

    private long nonStockOrder(long companyId,long customerId,String description,BigDecimal price,long product,String reference,Long event) {
        var company = companies.getView(companyId);
        var order = newOrder(companyId,customerId);
        order.setClientReference(reference);
        order.setOrderType("SERVICE");
        order.setStage("ACCEPTED");
        order.setAcceptedAt(Instant.now());
        order.setNotes(description);
        var rounded = com.webmall.shared.domain.MinorUnits.round(price,company.currency());
        var amounts = SaleAmounts.ofOrder(rounded,company);
        order.setSubtotal(rounded);
        order.setTaxTotal(amounts.tax());
        order.setTotal(amounts.total());
        var line = new OrderLine();
        line.setProductId(product);
        line.setCatalogProductId(product);
        line.setProductType("SERVICE");
        line.setCommercialDescription(description);
        line.setCompanyId(companyId);
        line.setBranchId(order.getBranchId());
        line.setQuantity(BigDecimal.ONE);
        line.setUnitPrice(price);
        line.setUnitCost(BigDecimal.ZERO);
        line.setLineTotal(rounded);
        order.addLine(line);
        campaigns.apply(order,company,event==null?"SERVICE":"EVENT",event);
        orders.saveAndFlush(order);
        campaigns.record(order);
        activity.record(order,"ACCEPTED",description,true,true);
        return order.getId();
    }

    private SalesOrder sellerOrder(long id) {
        var ctx = CompanyContextHolder.require();
        var order = orders.findForUpdateOfCompany(id,ctx.companyId()).orElseThrow(() -> new NotFoundException("Order",id));
        staff.requireBranchPermission(ORDER_MANAGE,order.getBranchId());
        check(ctx.features().contains("SERVICES") && List.of("SERVICE","BOOKING","MIXED").contains(order.getOrderType()),"Service access required");
        return order;
    }

    @PostMapping("/merchants/me/orders/{id}/proposal")
    public void issue(@PathVariable long id, @Valid @RequestBody Proposal proposal) {
        var order = sellerOrder(id);
        check(List.of("REQUESTED","QUOTED").contains(order.getStage()) && order.getStatus()==OrderStatus.PLACED
                && order.getQuoteRevision()==proposal.revision(),"Refresh before revising this quote");
        var company = companies.getView(order.getCompanyId());
        check(order.getCurrency().equals(company.currency()) && order.getTaxRate().compareTo(company.defaultTaxRate())==0
                && order.isPricesIncludeTax()==company.pricesIncludeTax(),"Tax or currency changed. Request a new order.");
        check(proposal.deposit().signum()==0 || companies.licensed(company.id(),"FINANCE"),"Deposits require Finance");
        var subtotal = BigDecimal.ZERO;
        db.sql("update reservation set status='CANCELLED' where order_id=? and status='HELD'").param(id).update();
        check(!"MIXED".equals(order.getOrderType()),"Cancel the stock reservation before reissuing");
        order.setScheduled(proposal.slot()!=null);
        var goods=proposal.items().stream().filter(Item::physical).toList();
        check(goods.size()<proposal.items().size(),"Include a service in this quotation");
        order.setOrderType(proposal.slot()==null ? "SERVICE" : "BOOKING");
        order.getLines().clear();
        for (var item : proposal.items()) {
            if (item.physical()) continue;
            long variant = item.variantId()==0 ? products.directService(company.id()) : item.variantId();
            var product = db.sql("""
                select p.id,p.product_type from product p join product_variant v on v.product_id=p.id
                where v.id=? and p.company_id=? and (p.product_type='SERVICE' or (p.product_type='DIGITAL' and p.online)) and p.status='ACTIVE'
                and v.active and (not p.booking_required or ?) and (not p.varied or v.id<>p.id)
                """).params(variant,company.id(), proposal.slot()!=null)
                .query((rs,i) -> new CatalogItem(rs.getLong(1),rs.getString(2))).optional()
                    .orElseThrow(() -> new BusinessRuleException("Select an active service and supply a time when required"));
            var line = new OrderLine();
            line.setCompanyId(company.id());
            line.setBranchId(order.getBranchId());
            if ("DIGITAL".equals(product.type()))
                check(company.sellsOnline() && companies.licensed(company.id(),"COMMERCE"),"Online commerce required");
            line.setCatalogProductId(product.id());
            line.setProductId(variant);
            line.setProductType(product.type());
            line.setCommercialDescription(item.description());
            line.setQuantity(item.quantity());
            line.setUnitPrice(item.price());
            line.setUnitCost(BigDecimal.ZERO);
            line.setLineTotal(com.webmall.shared.domain.MinorUnits.round(item.price().multiply(item.quantity()),company.currency()));
            subtotal=subtotal.add(line.getLineTotal());
            order.addLine(line);
        }
        if (order.isScheduled()) check("SERVICE".equals(order.getLines().get(0).getProductType()),
                "List the scheduled service first");
        if (!goods.isEmpty()) {
            check(company.sellsOnline() && companies.licensed(company.id(),"COMMERCE") &&
                    companies.licensed(company.id(),"INVENTORY"),"Online commerce and inventory required");
            staff.requireBranchPermission(INVENTORY_VIEW, order.getBranchId());
            order.setOrderType("MIXED");
            assembly.allocateMerchandise(order,goods);

            subtotal=order.getLines().stream().map(OrderLine::getLineTotal).reduce(BigDecimal.ZERO,BigDecimal::add);
        }
        var amounts = SaleAmounts.ofOrder(subtotal,company);
        check(proposal.deposit().compareTo(amounts.total())<=0,"Deposit exceeds total");
        order.setSubtotal(subtotal);
        order.setTotal(amounts.total());
        order.setTaxTotal(amounts.tax());
        String terms=proposal.terms();
        if (!goods.isEmpty()) terms += "\nPhysical items are handed over with the service.";
        if (proposal.slot()!=null) terms += "\nAppointment " + proposal.slot().start()+" – "+proposal.slot().end();
        check(terms.length()<=2000,"Shorten terms to include the appointment");
        order.setTerms(terms);
        order.setDeposit(proposal.deposit());
        order.setQuotedAt(Instant.now());
        order.setReservedUntil(proposal.validUntil());
        order.setValidUntil(proposal.validUntil());
        order.setQuoteRevision(proposal.revision()+1);
        order.setStage("QUOTED");
        orders.saveAndFlush(order);
        if (proposal.slot()!=null) calendar.hold(order,proposal.slot());
        var number = order.getReference()+"-Q"+order.getQuoteRevision();
        var event = activity.record(order,"QUOTED",number,true,false);
        try {
            var document = new Snapshot(number,order.getQuotedAt(),order.getCurrency(),proposal,amounts);
            db.sql("update order_activity set document_snapshot=? where id=? and document_snapshot is null")
                    .params(json.writeValueAsString(document),event).update();
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Cannot archive quotation",ex);
        }
    }

    @PostMapping("/customers/me/orders/{id}/decision")
    public void decide(@PathVariable long id,@Valid @RequestBody Decision decision) {
        var buyer = customers.require(ORDER_PLACE);
        var order = orders.findForUpdateOfCustomer(id,buyer.customerId()).orElseThrow(() -> new NotFoundException("Order",id));
        check("QUOTED".equals(order.getStage()) && order.getQuoteRevision()==decision.revision()
                && order.getValidUntil().isAfter(Instant.now()),"Quote expired or changed");
        if (!decision.accept()) {
            canceller.cancel(order,"DECLINED","Quotation declined");
            return;
        }
        check(companies.acceptsRequests(order.getCompanyId())
                && companies.getView(order.getCompanyId()).status()==com.webmall.company.domain.CompanyStatus.ACTIVE,"Service unavailable");
        if (order.isScheduled()) check(companies.licensed(order.getCompanyId(),"SCHEDULING"),"Scheduling unavailable");
        if (order.getLines().stream().anyMatch(line -> !"SERVICE".equals(line.getProductType()))) {
            check(companies.licensed(order.getCompanyId(),"COMMERCE"),"Commerce unavailable");
        }
        if (!order.isScheduled() || order.getDeposit().signum()==0) activity.deadline(order,null);
        if (order.isScheduled() && order.getDeposit().signum()==0) calendar.confirm(order);
        order.setAcceptedAt(Instant.now());
        order.setStage("ACCEPTED");
        activity.record(order,"ACCEPTED",null,true,true);
    }

    @PostMapping("/merchants/me/orders/{id}/advance")
    public void advance(@PathVariable long id,@RequestParam String from) {
        var order = sellerOrder(id);
        check(from.equals(order.getStage()) && order.getServiceCase()==null,"Refresh or resolve the open request");
        var received = payments.receivedFor(id);
        check(received.compareTo(order.getDeposit())>=0,"Record the agreed deposit first");
        if ("ACCEPTED".equals(from)) {
            check(!order.isScheduled() || order.getDeposit().signum()==0,"Record the deposit first");
            activity.transition(order,"CONFIRMED",null);
        }
        else if ("CONFIRMED".equals(from)) {
            if (order.isScheduled())
                check(db.sql("update reservation set status='COMPLETED' where order_id=? and status='CONFIRMED' and end_at<=current_timestamp")
                        .param(id).update()==1,"The booking has not ended");
            activity.transition(order,"COMPLETED",null);
        }
        else throw new BusinessRuleException("Invalid service transition");
    }
}
