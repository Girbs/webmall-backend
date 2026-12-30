package com.webmall.identity.service;

import com.webmall.identity.domain.Customer;
import com.webmall.identity.repository.CustomerRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.security.CompanyContext;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class Acquisition {
    private final com.webmall.rewards.Rewards rewards;
    private final CustomerService profiles;
    private final CustomerRepository customers;
    private final JdbcTemplate db;
    private final PasswordRecovery recovery;
    private final RecoveryMail mail;
    private final WhatsAppInvitations whatsapp;

    public record Buyer(@NotBlank @Size(max=254) String email, @Size(max=150) String name,
                        boolean consent, @Size(max=36) String referral, Long match) {}
    public record Match(long id, String label) {}

    public Match lookup(String email, CompanyContext ctx) {
        recovery.throttleCustomer("lookup:" + ctx.userId(), 20);
        return db.query("""
            select c.id,u.first_name from customer c join app_user u on c.user_id=u.id
            where (lower(u.email)=? or (u.phone=? and length(u.phone)>=8)) and c.verified_at is not null and c.status='ACTIVE' and u.status='ACTIVE'
            """, (rs,i) -> new Match(rs.getLong(1),rs.getString(2).substring(0,1)+"•••"),
            email.toLowerCase(Locale.ROOT),email).stream().findFirst().orElseThrow(
                () -> new BusinessRuleException("No verified match. Continue as walk-in or invite with consent."));
    }

    public record AcquisitionRow(long id, String branch, String agent, long registered, long activated, long pending,
                                 long firstPurchase, long converted) {}

    public java.util.List<AcquisitionRow> performance(CompanyContext ctx) {
        if (!ctx.owner()) throw new com.webmall.shared.exception.ForbiddenException("Company owner required.");
        return db.query("""
            select min(c.id), b.name, u.first_name, count(*), count(c.verified_at), count(*)-count(c.verified_at),
            sum(case when exists(select 1 from sales_order o where o.customer_id=c.id and o.checkout_key is null
                and o.status='SHIPPED' and o.stage in ('DELIVERED','PICKED_UP')
                and (select sum(p.amount) from payment p where p.order_id=o.id and p.status='RECEIVED')>=o.total)
                then 1 else 0 end),
            sum(case when exists(select 1 from reward_entry e where e.reference=cast(c.id as varchar)
                and e.reason='REFERRAL_REWARD' and not exists(select 1 from reward_entry r
                where r.order_id=e.order_id and r.reason='REVERSAL')) then 1 else 0 end)
            from customer c join branch b on b.id=c.registering_branch and b.company_id=c.registering_company
            join app_user u on u.id=c.registering_user where c.registering_company=?
            group by b.id,b.name,u.id,u.first_name order by b.name,u.first_name
            """,(rs,i)->new AcquisitionRow(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getLong(4),
                rs.getLong(5),rs.getLong(6),rs.getLong(7),rs.getLong(8)),ctx.companyId());
    }

    @Transactional
    public void resend(long branch, String email, CompanyContext ctx) {
        recovery.throttleCustomer("resend:"+ctx.userId(),10);
        db.queryForList("""
            select id from customer where registering_company=? and registering_branch=? and (contact_email=? or (activation_phone=? and contact_email is null))
            and user_id is null and consent_at is not null and status='ACTIVE' order by id desc limit 1 for update
            """,Long.class,ctx.companyId(),branch,email.toLowerCase(Locale.ROOT),email).stream().findFirst()
            .flatMap(customers::findById).ifPresent(c->{
                recovery.throttleCustomer("invite:"+c.getId(),3);
                invite(c,false);
            });
    }

    public Long counter(Buyer buyer, CompanyContext ctx, long branch) {
        if (buyer == null) return null;
        if (buyer.match()!=null) {
            var match=lookup(buyer.email(),ctx);
            if (buyer.match()!=match.id()) throw new BusinessRuleException("Search again before checkout.");
            refuseTeam(customers.teamMemberships(match.id(),ctx.companyId()));
            return match.id();
        }
        if (buyer.email().matches("[+][1-9][0-9]{7,14}")) {
            if (!whatsapp.enabled()) throw new BusinessRuleException("WhatsApp is unavailable. Use email or continue as walk-in.");
        } else if (!buyer.email().matches("[^@\\s]+@[^@\\s]+[.][^@\\s]+")) throw new BusinessRuleException("Enter a complete email address.");
        refuseTeam(customers.teamMembershipsByEmail(buyer.email(),ctx.companyId()));
        if (!buyer.consent()) throw new BusinessRuleException("Registration requires consent.");
        return create(buyer,ctx,branch,null).getId();
    }

    // A team member cannot be the buyer of their own company's sale: it would earn Webmall-funded rewards on a sale
    // the company controls end to end.
    private static void refuseTeam(long memberships) {
        if (memberships > 0) throw new BusinessRuleException("You cannot place an order with the company you work for.");
    }

    void attribute(Customer c, String code, Long fallback) {
        Long referrer = code==null || code.isBlank() ? fallback : db.query(
                "select id from app_user where referral_code=? and status='ACTIVE'",
                (rs,i)->rs.getLong(1),code.trim().toLowerCase(Locale.ROOT)).stream().findFirst()
                .orElseThrow(()->new BusinessRuleException("Check the referral code."));
        c.setReferredBy(referrer);
    }

    public Customer create(Buyer buyer, CompanyContext ctx, Long branch, String key) {
        if (buyer.name()==null || buyer.name().isBlank()) throw new BusinessRuleException("Enter the customer name.");
        var c=profiles.shopper();
        c.setAcquisitionSource(ctx==null?"ONLINE_CHECKOUT":"IN_STORE");
        c.setContactName(buyer.name().trim());
        if(ctx!=null && !buyer.email().contains("@")) c.setActivationPhone(buyer.email());
        else c.setContactEmail(buyer.email().toLowerCase(Locale.ROOT));
        if(ctx!=null) {
            c.setRegisteringUser(ctx.userId());
            c.setRegisteringCompany(ctx.companyId());
            c.setRegisteringBranch(branch);
        }
        attribute(c,buyer.referral(),c.getRegisteringUser());
        if (buyer.consent()) c.setConsentAt(Instant.now());
        if (key!=null) c.setGuestKey(AccessLinkService.hash(key));
        invite(c,key!=null);
        return customers.saveAndFlush(c);
    }

    private void invite(Customer c, boolean receipt) {
        String tracking=receipt?recovery.token():null;
        String activation=c.getConsentAt()!=null?recovery.token():null;
        if (receipt) {
            c.setTrackingHash(AccessLinkService.hash(tracking));
            c.setTrackingUntil(Instant.now().plusSeconds(30L*86400));
        }
        if (activation!=null) {
            c.setVerificationHash(AccessLinkService.hash(activation));
            c.setVerificationExpiresAt(Instant.now().plusSeconds(86400));
        }
        String email=c.getContactEmail();
        String phone=c.getActivationPhone();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            public void afterCommit() {
                try {
                    recovery.enqueue(()->{
                        if(email==null) whatsapp.send(phone,activation);
                        else mail.purchaseLink(email,tracking,activation);
                    });
                }
                catch (RuntimeException failure) {
                    org.slf4j.LoggerFactory.getLogger(Acquisition.class).warn("Purchase email could not be queued");
                }
            }
        });
    }

    public boolean repeated(String key) {
        return customers.findByGuestKey(AccessLinkService.hash(key)).isPresent();
    }

    public Customer track(String token) {
        return customers.findByTrackingHash(AccessLinkService.hash(token))
                .filter(c->c.getUser()==null && c.getTrackingUntil().isAfter(Instant.now()))
                .orElseThrow(()->new BusinessRuleException("This purchase link is no longer valid."));
    }

    @Transactional
    public void request(String token) {
        var c=track(token);
        recovery.throttleCustomer("invite:"+c.getId(),3);
        c.setConsentAt(Instant.now());
        invite(c,false);
    }

    @Transactional
    public void verifyEmail(String token,String email) {
        var c=pending(token);
        if(c.getActivationPhone()==null || c.getContactEmail()!=null) throw new BusinessRuleException("Check your invitation.");
        recovery.throttleCustomer("invite:"+c.getId(),3);
        c.setContactEmail(email.toLowerCase(Locale.ROOT));
        invite(c,false);
    }

    private Customer pending(String token) {
        return customers.findByVerificationHash(AccessLinkService.hash(token))
                .filter(x->x.getUser()==null && x.isActive() && x.getConsentAt()!=null
                        && x.getVerificationExpiresAt().isAfter(Instant.now()))
                .orElseThrow(()->new BusinessRuleException("Invalid or expired invitation."));
    }

    @Transactional
    public void activate(String token,String first,String last,String password) {
        var c=pending(token);
        String email=c.getContactEmail();
        if(email==null) throw new BusinessRuleException("Verify email before activation.");
        var fresh=recovery.reserved(email)?null:profiles.createIfAbsent(email);
        if(fresh==null) throw new BusinessRuleException("Sign in with your existing account or contact support.");
        var person=fresh.getUser();
        person.setPhone(c.getActivationPhone());
        person.setFirstName(first.trim());
        person.setLastName(last.trim());
        person.setPasswordHash(recovery.encode(password,new AccessLinkService.Invitation("",first+" "+last,email)));
        c.setUser(person);
        c.setVerifiedAt(Instant.now());
        c.setTermsAcceptedAt(Instant.now());
        c.setVerificationHash(null);
        c.setVerificationExpiresAt(null);
        c.setTrackingHash(null);
        profiles.saveNew(c);
        customers.flush();
        rewards.verified(person.getId(),c.getId());
    }
}
