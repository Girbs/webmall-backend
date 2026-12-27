package com.webmall.sales.service;

import com.webmall.company.api.CompanyLookup;
import com.webmall.identity.api.SellerMail;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

@Component
@EnableScheduling
public class SellerOrderMail {
    private static final Logger log = LoggerFactory.getLogger(SellerOrderMail.class);
    private final JdbcTemplate db;
    private final CompanyLookup companies;
    private final SellerMail mail;

    public SellerOrderMail(JdbcTemplate db, CompanyLookup companies, SellerMail mail) {
        this.db = db;
        this.companies = companies;
        this.mail = mail;
    }

    void enqueue(long id) {
        db.update("insert into seller_order_mail(order_id) values (?)", id);
    }

    private record Notice(long id, long company, String reference, String amount, int attempts) {}

    @Scheduled(initialDelayString = "${webmall.orders.mail-start-ms:10000}", fixedDelay = 5000)
    public void deliver() {
        db.update("""
                delete from seller_order_mail where order_id in
                (select id from sales_order where status='CANCELLED')
                """);
        var pending = db.query("""
                select o.id, o.company_id, o.reference, o.currency, o.total, m.attempts
                from seller_order_mail m join sales_order o on o.id=m.order_id
                where m.due_at <= current_timestamp order by m.due_at limit 25
                """, (rs, i) -> new Notice(rs.getLong(1), rs.getLong(2), rs.getString(3),
                rs.getString(4) + " " + rs.getBigDecimal(5).toPlainString(), rs.getInt(6)));
        for (var n : pending) {
            // Claim before network I/O. Another instance can retry after a crash.
            var next = OffsetDateTime.now().plusMinutes(1L << Math.min(n.attempts(), 6));
            if (db.update("""
                    update seller_order_mail set due_at=?, attempts=attempts+1
                    where order_id=? and attempts=? and due_at<=current_timestamp
                    """, next, n.id(), n.attempts()) != 1) continue;
            try {
                mail.orderPlaced(companies.getView(n.company()).email(), n.reference(), n.amount(), n.id());
                db.update("delete from seller_order_mail where order_id=?", n.id());
            } catch (RuntimeException ex) {
                log.warn("Seller notification pending for order {}, attempt {}", n.id(), n.attempts()+1);
            }
        }
    }
}
