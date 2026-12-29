package com.webmall.sales.service;

import com.webmall.rewards.Rewards;
import com.webmall.sales.api.OrderDtos.*;
import com.webmall.sales.repository.SalesOrderRepository;
import com.webmall.identity.api.CustomerLookup;
import com.webmall.company.api.CompanyLookup;
import com.webmall.shared.security.*;
import com.webmall.shared.exception.BusinessRuleException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.util.*;

@Service
@RequiredArgsConstructor
public class PromotionCheckout {
    private final Rewards rewards;
    private final CustomerAccessPolicy access;
    private final CustomerLookup customers;
    private final CompanyLookup companies;
    private final CustomerOrderService orders;
    private final SalesOrderRepository repository;

    public record Request(@Size(min=1,max=25) @NotNull List<@Valid @NotNull Confirmation> orders,
                          @Size(min=1,max=10) @NotNull List<@NotBlank @Size(max=48) String> codes,
                          @Size(max=10) Map<String,@NotNull BigDecimal> approved) {}
    public record Result(Map<String,BigDecimal> discounts,List<CustomerOrderView> placed) {}

    @Transactional
    public Result review(Request request) {
        var ctx=access.require(Permission.ORDER_PLACE);
        customers.lockForOrdering(ctx.customerId());
        var sorted=new TreeMap<Long,Confirmation>();
        var first=request.orders.get(0);
        var keys=new HashSet<String>();
        var previous=new ArrayList<CustomerOrderView>();
        for(var c:request.orders) {
            long company=companies.storefrontId(c.basket().merchant());
            if(sorted.put(company,c)!=null || !keys.add(c.clientReference().trim()) ||
                    !c.basket().addressId().equals(first.basket().addressId()) || !first.currency().equals(c.currency()))
                throw new BusinessRuleException("Use one currency, one address and distinct sellers.");
            repository.findByCustomerIdAndClientReference(ctx.customerId(),c.clientReference().trim())
                    .ifPresent(o->previous.add(orders.get(o.getId())));
        }
        if(!previous.isEmpty()) {
            if(previous.size()!=sorted.size() || request.approved==null ||
                    previous.stream().anyMatch(o->o.progress()==null) ||
                    previous.stream().map(o->o.progress().groupReference()).distinct().count()!=1)
                throw new BusinessRuleException("Check your order history before retrying.");
            return new Result(Map.of(),previous);
        }
        return apply(request,sorted,ctx.userId(),null);
    }

    @Transactional
    public Result guest(Request request,com.webmall.sales.web.GuestCheckoutController.Contact contact,String key) {
        var sorted=new TreeMap<Long,Confirmation>();
        for(var entry:request.orders) {
            if(sorted.put(companies.storefrontId(entry.basket().merchant()),entry)!=null
                    || !entry.currency().equals(request.orders.get(0).currency()))
                throw new BusinessRuleException("Use one currency and distinct sellers.");
        }
        var buyer=orders.guestBuyer(contact,key,request.orders,request.approved!=null);
        if(request.approved!=null && buyer==null) return new Result(Map.of(),List.of());
        return apply(request,sorted,-1L,new Guest(contact,buyer));
    }

    private record Guest(com.webmall.sales.web.GuestCheckoutController.Contact contact,Long buyer) {}

    private Result apply(Request request,TreeMap<Long,Confirmation> sorted,long user,Guest guest) {
        var first=request.orders.get(0);
        var gross=BigDecimal.ZERO;
        boolean automatic=false;
        boolean allowsCoupons=true;
        for(var c:sorted.values()) {
            var quote=guest==null ? orders.quote(c.basket()) :
                    orders.guestQuote(new com.webmall.sales.web.GuestCheckoutController.Preview(guest.contact,c.basket()));
            if(!quote.currency().equals(c.currency()) || quote.total().compareTo(c.total())!=0)
                throw new BusinessRuleException("Prices changed. Review your bag.");
            allowsCoupons &= quote.allowsCoupons();
            automatic |= !quote.discounts().isEmpty();
            gross=gross.add(quote.total());
        }
        var discounts=rewards.price(user,request.codes,first.currency(),gross,"ONLINE",automatic);
        boolean hasCoupon=rewards.hasCoupon(discounts.keySet());
        if(hasCoupon && !allowsCoupons) throw new BusinessRuleException("This promotion cannot be combined with coupons.");
        if(request.approved==null) return new Result(discounts,List.of());
        if(!discounts.keySet().equals(request.approved.keySet()) ||
                discounts.entrySet().stream().anyMatch(e->e.getValue().compareTo(request.approved.get(e.getKey()))!=0))
            throw new BusinessRuleException("Discounts changed. Review checkout again.");
        String group=UUID.randomUUID().toString();
        var unallocated=new LinkedHashMap<>(discounts);
        var placed=new ArrayList<CustomerOrderView>();
        for(var c:sorted.values()) {
            var shares=new LinkedHashMap<String,BigDecimal>();
            var room=c.total();
            for(var e:unallocated.entrySet()) {
                var share=e.getValue().min(room);
                if(share.signum()>0) shares.put(e.getKey(),share);
                e.setValue(e.getValue().subtract(share));
                room=room.subtract(share);
            }
            var discount=c.total().subtract(room);
            var order=guest==null ? orders.discounted(c,group,discount,hasCoupon) :
                    orders.guestPlace(c,group,guest.buyer,guest.contact,discount);
            shares.forEach((code,value)->{
                if(code.startsWith("@POINTS-")) {
                    var total=discounts.get(code);
                    var before=total.subtract(unallocated.get(code)).subtract(value);
                    rewards.settlePoints(user,first.currency(),code,total,before,value,order.id());
                } else rewards.redeem(code,order.id(),value);
            });
            if(guest==null) placed.add(order);

        }
        return new Result(discounts,placed);
    }
}
