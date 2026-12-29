package com.webmall.sales.service;

import com.webmall.company.api.CompanyLookup;
import com.webmall.sales.domain.OrderStatus;
import com.webmall.sales.domain.SalesOrder;
import com.webmall.sales.repository.PaymentRepository;
import com.webmall.sales.repository.SalesOrderRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.*;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import static com.webmall.shared.security.Permission.*;

@Service
@RequiredArgsConstructor
@Transactional
public class OrderWorkflow {
    private final com.webmall.rewards.Rewards rewards;
    private final OrderActivity activity;
    private final SalesOrderRepository orders;
    private final PaymentRepository payments;
    private final OrderCanceller canceller;
    private final ShipmentService shipping;
    private final AccessPolicy sellers;
    private final CustomerAccessPolicy customers;
    private final CompanyLookup companies;
    private final JdbcClient db;

    public record Action(@NotBlank String action,@Size(max=1000) String text, @Future Instant expectedReady) {}
    public record Location(@NotNull @Size(max=400) String location) {}

    private static void check(boolean valid,String error) {
        if(!valid) throw new BusinessRuleException(error);
    }

    public List<OrderActivity.Pickup> pickups(String slug) {
        customers.require(ORDER_PLACE);
        return activity.locations(companies.storefrontId(slug));
    }

    public record PendingReply(long orderId, String reference, long messageId, Instant occurredAt) {}

    // Only a seller message answers the customer. Fulfillment updates must not clear the queue.
    @Transactional(readOnly = true)
    public List<PendingReply> pendingReplies(Long branchId) {
        var scope = sellers.branchScope(ORDER_VIEW);
        if (branchId != null) sellers.requireBranchPermission(ORDER_VIEW, branchId);
        boolean all = branchId == null && scope.all();
        var branches = branchId == null ? scope.branchIds() : java.util.Set.of(branchId);
        if (!all && branches.isEmpty()) return List.of();
        String sql = """
            select o.id as order_id, o.reference, a.id as message_id, a.occurred_at
            from sales_order o join order_activity a on a.order_id=o.id
            where o.company_id=:company and a.event_type='CUSTOMER_MESSAGE'
            and not exists (select 1 from order_activity later where later.order_id=o.id
                and later.id>a.id and later.event_type in ('CUSTOMER_MESSAGE','SELLER_MESSAGE'))
            """ + (all ? "" : " and o.branch_id in (:branches)") + " order by a.id desc limit 50";
        var query = db.sql(sql).param("company", CompanyContextHolder.require().companyId());
        if (!all) query.param("branches", branches);
        return query.query(PendingReply.class).list();
    }

    public List<OrderActivity.Pickup> settings() {
        return activity.locations(sellers.requireCompanyPermission(COMPANY_MANAGE).companyId());
    }

    public void configure(Long branch,Location data) {
        var ctx=sellers.requireCompanyPermission(COMPANY_MANAGE);
        check(db.sql("select id from branch where company_id=? and id=? and status='ACTIVE' and branch_type='RETAIL_STORE' for update")
                .params(ctx.companyId(),branch).query(Long.class).optional().isPresent(),"Choose an active retail store.");
        db.sql("delete from order_pickup where branch_id=?").param(branch).update();
        if(!data.location().isBlank())
            db.sql("insert into order_pickup(branch_id,location) values(?,?)").params(branch,data.location().strip()).update();
    }

    public void customer(Long id,Action action) {
        var ctx=customers.require(ORDER_PLACE);
        var order=orders.findForUpdateOfCustomer(id,ctx.customerId()).orElseThrow(()->new NotFoundException("Order",id));
        check(order.getStage()!=null,"This order predates order conversations.");
        String text=required(action);
        switch(action.action()) {
            case "MESSAGE" -> activity.record(order,"CUSTOMER_MESSAGE",text,false,true);
            case "RETURN","DISPUTE" -> {
                check(order.getServiceCase()==null,"A request is already open.");
                if(action.action().equals("RETURN"))
                    check(List.of("DELIVERED","PICKED_UP","COMPLETED").contains(order.getStage()),"Only received items can be returned.");
                order.setServiceCase(action.action());
                activity.record(order,action.action()+"_REQUESTED",text,true,true);
            }
            default -> throw new BusinessRuleException("Unknown customer action.");
        }
    }

    private String required(Action action) {
        check(action.text()!=null&&!action.text().isBlank(),"Enter a message or reason.");
        return action.text().strip();
    }

    public void seller(Long id,Action action) {
        var ctx=CompanyContextHolder.require();
        var order=orders.findForUpdateOfCompany(id,ctx.companyId()).orElseThrow(()->new NotFoundException("Order",id));
        sellers.requireBranchPermission(ORDER_MANAGE,order.getBranchId());
        String stage=order.getStage();
        check(stage!=null,"This order uses the original fulfillment workflow.");
        if (!"SALE".equals(order.getOrderType()) && !java.util.Set.of("MESSAGE","RESOLVE").contains(action.action()))
            throw new BusinessRuleException("Use service actions for this order");
        String stale="Order status changed. Refresh the order.";
        switch(action.action()) {
            case "MESSAGE" -> activity.record(order,"SELLER_MESSAGE",required(action),true,false);
            case "RESOLVE" -> {
                check(order.getServiceCase()!=null,"No open request.");
                activity.record(order,order.getServiceCase()+"_RESOLVED",required(action),true,true);
                order.setServiceCase(null);
            }
            case "ACCEPT" -> {
                check(stage.equals("PENDING"),stale);
                OrderActivity.checkTime(order);
                order.setExpectedReady(action.expectedReady());
                activity.transition(order,"CONFIRMED",null);
                activity.deadline(order,order.getTotal().signum()>0 && payments.receivedFor(id).signum()==0?activity.payment:null);
            }
            case "DECLINE" -> {
                check(stage.equals("PENDING"),stale);
                canceller.cancel(order,"DECLINED",required(action));
            }
            case "PREPARE" -> {
                check(stage.equals("CONFIRMED"),stale);
                OrderActivity.checkTime(order);
                activity.transition(order,"PREPARING",null);
            }
            case "READY" -> {
                check(stage.equals("PREPARING"),stale);
                OrderActivity.checkTime(order);
                if(order.getPickupLocation()!=null && payments.receivedFor(id).signum()==0)
                    activity.deadline(order,activity.pickup);
                activity.transition(order,"READY",order.getPickupLocation());
            }
            case "COLLECT" -> {
                check(stage.equals("READY") && order.getPickupLocation()!=null,stale);
                shipping.collect(id);
            }
            case "COMPLETE" -> {
                check(stage.equals("DELIVERED")||stage.equals("PICKED_UP"),stale);
                check(order.getServiceCase()==null,"Resolve the open request first.");
                activity.transition(order,"COMPLETED",null);
                rewards.completed(order,payments.receivedFor(id));
            }
            default -> throw new BusinessRuleException("Unknown seller action.");
        }
    }

    // Invoked separately per order so a stock count cannot roll back unrelated cancellations.
    public void reviewDeadline(long id,long company) {
        var order=orders.findForUpdateOfCompany(id,company).orElse(null);
        if(order==null||order.getReservedUntil()==null||order.getStatus()!=OrderStatus.PLACED) return;
        if(payments.receivedFor(id).signum()>0) return;
        if(!order.getReservedUntil().isAfter(Instant.now())) {
            canceller.cancel(order,"EXPIRED","The unpaid reservation deadline passed.");
        } else if(!order.isReminderSent() && order.getReservedUntil().isBefore(Instant.now().plusSeconds(7200))) {
            order.setReminderSent(true);
            activity.record(order,"RESERVATION_ENDING",null,true,true);
        }
    }
}
