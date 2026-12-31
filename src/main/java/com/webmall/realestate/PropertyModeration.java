package com.webmall.realestate;

import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Platform oversight of the Real Estate module. Callers are already authenticated as the platform owner by
 * PlatformController; nothing here is reachable from the merchant or customer APIs.
 */
@Service
public class PropertyModeration {
    private static final Logger log = LoggerFactory.getLogger(PropertyModeration.class);
    private final JdbcClient db;

    PropertyModeration(JdbcClient db) { this.db = db; }

    public record Listing(long id, String reference, String title, String company, long companyId, String status,
                          String availability, String city, long reports, Instant publishedAt) {}
    public record Report(long property, String title, String company, String reason, Instant reportedAt) {}
    public record Sender(long userId, String email, String company, long recipients, long recommendations) {}
    public record Overview(long published, long suspended, long openReports, long recommendationsToday,
                           long invitationsToday, List<Sender> topSenders) {}

    @Transactional(readOnly = true)
    public List<Listing> listings(String status, String search) {
        return db.sql("""
            select p.id,p.sku,p.name,c.display_name,c.id,d.listing_status,d.availability,d.city,
                   (select count(*) from property_report r where r.product_id=p.id and r.decision is null),d.published_at
            from property_detail d join product p on p.id=d.product_id join company c on c.id=p.company_id
            where (:status='' or d.listing_status=:status)
              and (:q='' or position(lower(:q) in lower(p.name))>0 or position(lower(:q) in lower(c.display_name))>0
                   or position(lower(:q) in lower(p.sku))>0)
            order by (select count(*) from property_report r where r.product_id=p.id and r.decision is null) desc,p.id desc limit 100
            """).param("status", status).param("q", search.trim()).query((rs, i) -> new Listing(rs.getLong(1), rs.getString(2),
                rs.getString(3), rs.getString(4), rs.getLong(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getLong(9),
                rs.getTimestamp(10) == null ? null : rs.getTimestamp(10).toInstant())).list();
    }

    @Transactional(readOnly = true)
    public List<Report> reports() {
        return db.sql("""
            select r.product_id,p.name,c.display_name,r.reason,r.created_at from property_report r
            join product p on p.id=r.product_id join company c on c.id=p.company_id
            where r.decision is null order by r.created_at limit 100
            """).query((rs, i) -> new Report(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getTimestamp(5).toInstant())).list();
    }

    /** Suspending hides the listing everywhere and stops its owner from republishing it. */
    @Transactional
    public void suspend(long owner, long id, boolean suspend) {
        var found = db.sql("select listing_status,company_id from property_detail where product_id=? for update").param(id)
                .query((rs, i) -> new Object[]{rs.getString(1), rs.getLong(2)}).optional()
                .orElseThrow(() -> new NotFoundException("Property", id));
        if (suspend) {
            db.sql("update property_detail set listing_status='SUSPENDED' where product_id=?").param(id).update();
        } else if ("SUSPENDED".equals(found[0])) {
            db.sql("update property_detail set listing_status='DRAFT' where product_id=?").param(id).update();
        } else throw new BusinessRuleException("This listing is not suspended");
        db.sql("update property_report set decision=? where product_id=? and decision is null")
                .params(suspend ? "SUSPENDED" : "DISMISSED", id).update();
        audit(owner, (Long) found[1], (suspend ? "Suspended" : "Restored") + " property #" + id);
    }

    @Transactional
    public void dismissReports(long owner, long id) {
        if (db.sql("update property_report set decision='DISMISSED' where product_id=? and decision is null").param(id).update() == 0)
            throw new NotFoundException("Report", id);
        audit(owner, db.sql("select company_id from property_detail where product_id=?").param(id).query(Long.class).single(),
                "Dismissed reports of property #" + id);
    }

    /** Same trail as license and company decisions, so one history shows everything done to a company. */
    private void audit(long owner, long company, String details) {
        db.sql("insert into platform_audit(actor_id,company_id,action,details) values (?,?,?,?)")
                .params(owner, company, "Real estate", details).update();
        log.info("Property moderation owner={} company={} {}", owner, company, details);
    }

    @Transactional(readOnly = true)
    public Overview overview() {
        long published = count("select count(*) from property_detail where listing_status='PUBLISHED'");
        long suspended = count("select count(*) from property_detail where listing_status='SUSPENDED'");
        long reports = count("select count(*) from property_report where decision is null");
        long recommendations = count("select count(*) from property_recommendation where created_at>current_timestamp - interval '1' day");
        long invitations = count("select count(*) from property_invitation where sent_at>current_timestamp - interval '1' day");
        var senders = db.sql("""
            select r.sender_user_id,u.email,c.display_name,count(distinct r.recipient_email),count(*)
            from property_recommendation r join app_user u on u.id=r.sender_user_id join company c on c.id=r.company_id
            where r.created_at>current_timestamp - interval '1' day group by r.sender_user_id,u.email,c.display_name
            order by count(distinct r.recipient_email) desc limit 10
            """).query((rs, i) -> new Sender(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getLong(5))).list();
        return new Overview(published, suspended, reports, recommendations, invitations, senders);
    }

    private long count(String sql) { return db.sql(sql).query(Long.class).single(); }
}
