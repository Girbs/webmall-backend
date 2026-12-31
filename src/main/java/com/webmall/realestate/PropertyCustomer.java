package com.webmall.realestate;

import com.webmall.identity.service.PasswordRecovery;
import com.webmall.identity.service.RecoveryMail;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.CustomerContextHolder;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

/** What a signed-in customer does with properties: save them, ask about them and read broker recommendations. */
@RestController
@RequestMapping("/webmall/api/v1/customers/me/properties")
@Transactional
public class PropertyCustomer {
    private final JdbcClient db;
    private final PropertyMarketplace market;
    private final PasswordRecovery recovery;
    private final RecoveryMail mail;

    PropertyCustomer(JdbcClient db, PropertyMarketplace market, PasswordRecovery recovery, RecoveryMail mail) {
        this.db = db;
        this.market = market;
        this.recovery = recovery;
        this.mail = mail;
    }

    /** A saved or recommended item. {@code property} is null once the listing is no longer public. */
    public record Saved(long id, Instant savedAt, PropertyMarketplace.Card property) {}
    public record Recommended(long id, long propertyId, String company, String broker, String message, Instant recommendedAt,
                              PropertyMarketplace.Card property) {}
    public record Inquiry(@NotNull Long propertyId, @NotBlank @Size(max = 2000) String message,
                          @NotNull @Pattern(regexp = "EMAIL|PHONE") String contactMethod, @Size(max = 40) String contactPhone) {}
    public record Sent(long id, long propertyId, String title, String company, String status, String message, Instant createdAt) {}
    public record Report(@NotBlank @Size(max = 500) String reason) {}

    private long customer() { return CustomerContextHolder.require().customerId(); }

    private void requirePublic(long id) {
        if (market.cards(List.of(id)).isEmpty()) throw new NotFoundException("Property", id);
    }

    // ---- favorites ----

    @GetMapping("/favorites")
    @Transactional(readOnly = true)
    public List<Saved> favorites() {
        long me = customer();
        var rows = db.sql("select product_id,created_at from customer_favorite where customer_id=? order by created_at desc,product_id desc limit 200")
                .param(me).query((rs, i) -> Map.entry(rs.getLong(1), rs.getTimestamp(2).toInstant())).list();
        var cards = market.cards(rows.stream().map(Map.Entry::getKey).toList());
        return rows.stream().map(row -> new Saved(row.getKey(), row.getValue(), cards.get(row.getKey()))).toList();
    }

    @GetMapping("/favorites/ids")
    @Transactional(readOnly = true)
    public List<Long> favoriteIds() {
        return db.sql("select product_id from customer_favorite where customer_id=?").param(customer()).query(Long.class).list();
    }

    @PutMapping("/favorites/{id}")
    public void save(@PathVariable long id) {
        long me = customer();
        requirePublic(id);
        if (db.sql("select count(*) from customer_favorite where customer_id=? and product_id=?").params(me, id)
                .query(Integer.class).single() == 0) {
            if (db.sql("select count(*) from customer_favorite where customer_id=?").param(me).query(Integer.class).single() >= 200)
                throw new BusinessRuleException("You can save up to 200 properties. Remove some first.");
            db.sql("insert into customer_favorite(customer_id,product_id) values (?,?)").params(me, id).update();
        }
    }

    @DeleteMapping("/favorites/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable long id) {
        db.sql("delete from customer_favorite where customer_id=? and product_id=?").params(customer(), id).update();
    }

    // ---- recommendations, inquiries and reports ----

    @GetMapping("/recommendations")
    @Transactional(readOnly = true)
    public List<Recommended> recommendations() {
        long me = customer();
        var rows = db.sql("""
            select r.id,r.product_id,c.display_name,trim(concat(u.first_name,' ',coalesce(u.last_name,''))),r.message,r.created_at
            from property_recommendation r join company c on c.id=r.company_id join app_user u on u.id=r.sender_user_id
            where r.customer_id=? and r.status='ACTIVE' order by r.created_at desc,r.id desc limit 200
            """).param(me).query((rs, i) -> new Object[]{rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getTimestamp(6).toInstant()}).list();
        var cards = market.cards(rows.stream().map(row -> (Long) row[1]).toList());
        return rows.stream().map(row -> new Recommended((Long) row[0], (Long) row[1], (String) row[2], (String) row[3],
                (String) row[4], (Instant) row[5], cards.get((Long) row[1]))).toList();
    }

    /** Dismissing hides a recommendation. It never touches the customer's own saved properties. */
    @DeleteMapping("/recommendations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismiss(@PathVariable long id) {
        if (db.sql("update property_recommendation set status='DISMISSED',resolved_at=current_timestamp where id=? and customer_id=? and status='ACTIVE'")
                .params(id, customer()).update() != 1) throw new NotFoundException("Recommendation", id);
    }

    @PostMapping("/inquiries")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> ask(@Valid @RequestBody Inquiry request) {
        long me = customer();
        recovery.throttleCustomer("property-inquiry:" + me, 10);
        requirePublic(request.propertyId());
        String phone = request.contactPhone() == null || request.contactPhone().isBlank() ? null : request.contactPhone().trim();
        if ("PHONE".equals(request.contactMethod()) && phone == null) throw new BusinessRuleException("Enter a telephone number");
        if (db.sql("select count(*) from property_inquiry where customer_id=? and product_id=? and status<>'CLOSED'")
                .params(me, request.propertyId()).query(Integer.class).single() >= 3)
            throw new BusinessRuleException("You already have open inquiries about this property");
        var target = db.sql("select company_id,broker_user_id,(select name from product where id=?) from property_detail where product_id=?")
                .params(request.propertyId(), request.propertyId())
                .query((rs, i) -> new Object[]{rs.getLong(1), rs.getObject(2, Long.class), rs.getString(3)}).single();
        var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
        db.sql("""
            insert into property_inquiry(product_id,company_id,customer_id,broker_user_id,message,contact_method,contact_phone)
            values (?,?,?,?,?,?,?)
            """).params(request.propertyId(), target[0], me, target[1], request.message().trim(), request.contactMethod(), phone)
                .update(keys, "id");
        long id = keys.getKey().longValue();
        notifyBroker((Long) target[0], (Long) target[1], (String) target[2], id);
        return Map.of("id", id);
    }

    private void notifyBroker(long company, Long broker, String title, long inquiry) {
        String email = broker != null
                ? db.sql("select email from app_user where id=?").param(broker).query(String.class).optional().orElse(null)
                : db.sql("select email from company where id=?").param(company).query(String.class).optional().orElse(null);
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override public void afterCommit() {
                        recovery.enqueue(() -> mail.propertyInquiry(email, title, inquiry));
                    }
                });
    }

    @GetMapping("/inquiries")
    @Transactional(readOnly = true)
    public List<Sent> inquiries() {
        return db.sql("""
            select i.id,i.product_id,p.name,c.display_name,i.status,i.message,i.created_at
            from property_inquiry i join product p on p.id=i.product_id join company c on c.id=i.company_id
            where i.customer_id=? order by i.id desc limit 100
            """).param(customer()).query((rs, i) -> new Sent(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant())).list();
    }

    @PostMapping("/{id}/report")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void report(@PathVariable long id, @Valid @RequestBody Report report) {
        long me = customer();
        recovery.throttleCustomer("property-report:" + me, 10);
        requirePublic(id);
        if (db.sql("select count(*) from property_report where product_id=? and customer_id=?").params(id, me)
                .query(Integer.class).single() == 0)
            db.sql("insert into property_report(product_id,customer_id,reason) values (?,?,?)")
                    .params(id, me, report.reason().trim()).update();
    }
}
