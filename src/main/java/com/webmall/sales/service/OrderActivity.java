package com.webmall.sales.service;

import com.webmall.sales.domain.SalesOrder;
import com.webmall.shared.exception.BusinessRuleException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
public class OrderActivity {
    private final JdbcClient db;
    final Duration response, payment, pickup;

    public OrderActivity(JdbcClient db,
                         @Value("${webmall.orders.response:24h}") Duration response,
                         @Value("${webmall.orders.payment:48h}") Duration payment,
                         @Value("${webmall.orders.pickup:72h}") Duration pickup) {
        this.db=db;
        this.response=response;
        this.payment=payment;
        this.pickup=pickup;
        if (List.of(response,payment,pickup).stream().anyMatch(d->d.isNegative()||d.isZero()))
            throw new IllegalArgumentException("Order deadlines must be positive");
    }

    public record Entry(long id,String eventType,String detail,Instant occurredAt) {}
    public record Pickup(long branchId,String location) {}

    public List<Pickup> locations(long company) {
        return db.sql("""
                select p.branch_id,p.location from order_pickup p join branch b on b.id=p.branch_id
                join company c on c.id=b.company_id where c.id=? and c.status='ACTIVE' and c.sells_online
                and b.status='ACTIVE' and b.branch_type='RETAIL_STORE' order by p.branch_id
                """).param(company).query(Pickup.class).list();
    }

    public List<Entry> history(long id) {
        return db.sql("select id,event_type,detail,occurred_at from order_activity where order_id=? order by id")
                .param(id).query(Entry.class).list();
    }

    long record(SalesOrder order,String event,String detail,boolean customer,boolean seller) {
        if(order.getStage()==null) return 0;
        var keys=new GeneratedKeyHolder();
        db.sql("insert into order_activity(order_id,event_type,detail) values(?,?,?)")
                .params(order.getId(),event,detail).update(keys,"id");
        long id=keys.getKey().longValue();
        if(customer) queue(id,false);
        if(seller) queue(id,true);
        return id;
    }

    private void queue(long id,boolean seller) {
        db.sql("insert into order_activity_mail(activity_id,seller) values(?,?)").params(id,seller).update();
    }

    void releaseBookings(long id) {
        db.sql("update reservation set status='CANCELLED' where order_id=? and status in ('HELD','CONFIRMED')").param(id).update();
    }

    void transition(SalesOrder order,String stage,String detail) {
        order.setStage(stage);
        record(order,stage,detail,true,false);
    }

    void deadline(SalesOrder order,Duration duration) {
        // Retire queued reminders when payment, shipping or a new deadline supersedes them.
        if (order.isReminderSent()) {
            db.sql("""
                    delete from order_activity_mail where activity_id in
                    (select id from order_activity where order_id=? and event_type='RESERVATION_ENDING')
                    """).param(order.getId()).update();
        }
        order.setReservedUntil(duration==null?null:Instant.now().plus(duration));
        order.setReminderSent(false);
    }

    static void checkTime(SalesOrder order) {
        if(order.getReservedUntil()!=null && !order.getReservedUntil().isAfter(Instant.now()))
            throw new BusinessRuleException("The reservation deadline has passed. Refresh this order.");
    }
}
