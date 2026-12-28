package com.webmall.sales.service;

import com.webmall.identity.service.RecoveryMail;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.sql.Timestamp;

@Component
@RequiredArgsConstructor
@Slf4j
public class OrderJobs {
    private final JdbcClient db;
    private final OrderWorkflow workflow;
    private final RecoveryMail mail;
    record Deadline(long id,long companyId) {}
    record Notice(long id,long orderId,String reference,String eventType,boolean seller,String email,int attempts) {}

    @Scheduled(fixedDelayString="${webmall.orders.sweep-ms:60000}")
    public void expire() {
        var due=db.sql("""
            select id,company_id from sales_order where status='PLACED' and reserved_until<=?
            and (not reminder_sent or reserved_until<=current_timestamp) order by reserved_until
            """).param(Timestamp.from(Instant.now().plusSeconds(7200))).query(Deadline.class).list();
        for(var item:due) {
            try { workflow.reviewDeadline(item.id(),item.companyId()); }
            catch(RuntimeException failure) { log.warn("Reservation review deferred for order {}",item.id()); }
        }
    }

    @Scheduled(initialDelayString="${webmall.orders.mail-start-ms:10000}",fixedDelay=5000)
    public void deliver() {
        // Retries must not send an obsolete fulfillment instruction after a later transition.
        db.sql("""
            delete from order_activity_mail where activity_id in (
              select a.id from order_activity a join sales_order o on o.id=a.order_id
              join order_activity_mail m on m.activity_id=a.id
              where m.due_at<=current_timestamp and (
                (a.event_type='PLACED' and o.stage<>'PENDING') or
                (a.event_type in ('CONFIRMED','PREPARING','READY','PARTIALLY_SHIPPED','SHIPPED')
                  and a.event_type<>o.stage)))
            """).update();
        var pending=db.sql("""
            select a.id,a.order_id,o.reference,a.event_type,m.seller,
                   case when m.seller then c.email else u.email end as email,m.attempts
            from order_activity_mail m join order_activity a on a.id=m.activity_id
            join sales_order o on o.id=a.order_id join company c on c.id=o.company_id
            join customer b on b.id=o.customer_id left join app_user u on u.id=b.user_id
            where m.due_at<=current_timestamp order by m.due_at,a.id limit 40
            """).query(Notice.class).list();
        for(var n:pending) {
            if(n.email()==null && !n.seller()) {
                db.sql("delete from order_activity_mail where activity_id=? and seller=false").param(n.id()).update();
                continue;
            }
            var next=Instant.now().plusSeconds(60L<<Math.min(6,n.attempts()));
            if(db.sql("update order_activity_mail set due_at=?,attempts=attempts+1 where activity_id=? and seller=? and attempts=? and due_at<=current_timestamp")
                    .params(Timestamp.from(next),n.id(),n.seller(),n.attempts()).update()!=1) continue;
            try {
                mail.orderActivity(n.email(),n.reference(),n.eventType(),n.orderId(),n.id(),n.seller());
                db.sql("delete from order_activity_mail where activity_id=? and seller=?").params(n.id(),n.seller()).update();
            } catch (RuntimeException failure) {
                String reason = n.email() == null || n.email().isBlank() ? "missing recipient"
                        : !(n.seller() ? mail.enabled() : mail.customerEnabled()) ? "mail configuration"
                        : "provider or transport failure";
                log.warn("Pending order activity email {} event={} audience={} attempt={} reason={}",
                        n.id(), n.eventType(), n.seller() ? "seller" : "customer", n.attempts()+1, reason);
            }
        }
    }
}
