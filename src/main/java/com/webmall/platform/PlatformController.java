package com.webmall.platform;

import com.webmall.shared.security.SessionPolicy;
import com.webmall.rewards.PlatformRewards;
import com.webmall.rewards.RewardService;
import com.webmall.rewards.Rewards;
import com.webmall.branch.domain.BranchType;
import com.webmall.company.domain.CompanyStatus;
import com.webmall.identity.domain.User;
import com.webmall.identity.service.PasswordRecovery;
import com.webmall.identity.repository.UserRepository;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.security.UnauthenticatedException;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

/** Platform administration. Never grants a tenant context or accepts a merchant session. */
@RestController
@RequestMapping("/webmall/api/v1/platform")
public class PlatformController {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(PlatformController.class);
    private static final String PRINCIPAL = PlatformController.class.getName();
    private final UserRepository users;
    private final EntityManager em;
    private final PasswordEncoder encoder;
    private final long ownerId;
    private final String ownerEmail;

    private final SessionPolicy policy;

    private final PlatformAdministration administration;

    private final PasswordRecovery recovery;
    private final RewardService campaigns;
    private final Rewards rewards;

    private final PlatformRewards administrationOfRewards;

    @org.springframework.beans.factory.annotation.Autowired
    private com.webmall.realestate.PropertyModeration properties;

    @GetMapping("/real-estate/overview")
    public com.webmall.realestate.PropertyModeration.Overview propertyOverview(HttpServletRequest request) {
        authenticatedOwner(request);
        return properties.overview();
    }

    @GetMapping("/real-estate/listings")
    public List<com.webmall.realestate.PropertyModeration.Listing> propertyListings(HttpServletRequest request,
            @RequestParam(defaultValue="") @jakarta.validation.constraints.Pattern(regexp="|DRAFT|PUBLISHED|ARCHIVED|SUSPENDED") String status,
            @RequestParam(defaultValue="") @Size(max=100) String search) {
        authenticatedOwner(request);
        return properties.listings(status, search);
    }

    @GetMapping("/real-estate/reports")
    public List<com.webmall.realestate.PropertyModeration.Report> propertyReports(HttpServletRequest request) {
        authenticatedOwner(request);
        return properties.reports();
    }

    @PostMapping(value="/real-estate/listings/{id}/suspend",consumes="application/json")
    public void suspendProperty(HttpServletRequest request,@PathVariable long id) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        properties.suspend(authenticatedOwner(request).getId(), id, true);
    }

    @PostMapping(value="/real-estate/listings/{id}/restore",consumes="application/json")
    public void restoreProperty(HttpServletRequest request,@PathVariable long id) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        properties.suspend(authenticatedOwner(request).getId(), id, false);
    }

    @PostMapping(value="/real-estate/listings/{id}/dismiss-reports",consumes="application/json")
    public void dismissPropertyReports(HttpServletRequest request,@PathVariable long id) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        properties.dismissReports(authenticatedOwner(request).getId(), id);
    }

    @PostMapping(value="/rewards/credit",consumes="application/json")
    public void credit(HttpServletRequest request,@Valid @RequestBody Rewards.Grant grant) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        rewards.grant(authenticatedOwner(request).getId(),grant);
    }

    @PostMapping(value="/rewards/adjust",consumes="application/json")
    public Rewards.CustomerBalance adjust(HttpServletRequest request,@Valid @RequestBody Rewards.Adjustment data) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        return rewards.adjust(authenticatedOwner(request).getId(),data);
    }

    @PostMapping(value="/rewards/settings",consumes="application/json")
    public void configure(HttpServletRequest request,@Valid @RequestBody Rewards.Setting data) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        rewards.configure(authenticatedOwner(request).getId(),data);
    }

    @GetMapping("/rewards/overview")
    public PlatformRewards.Overview rewardOverview(HttpServletRequest request) {
        authenticatedOwner(request);
        return administrationOfRewards.overview();
    }

    @GetMapping("/rewards/customers")
    public List<PlatformRewards.CustomerRow> rewardCustomers(HttpServletRequest request,
            @RequestParam(defaultValue="") @Size(max=100) String search) {
        authenticatedOwner(request);
        return administrationOfRewards.customers(search);
    }

    @GetMapping("/rewards/customers/{id}")
    public PlatformRewards.Detail rewardCustomer(HttpServletRequest request,@PathVariable long id) {
        authenticatedOwner(request);
        return administrationOfRewards.customer(id);
    }

    @GetMapping("/rewards/ledger")
    public List<PlatformRewards.Entry> rewardLedger(HttpServletRequest request) {
        authenticatedOwner(request);
        return administrationOfRewards.ledger();
    }

    @GetMapping("/rewards/vouchers")
    public List<PlatformRewards.Voucher> rewardVouchers(HttpServletRequest request) {
        authenticatedOwner(request);
        return administrationOfRewards.vouchers();
    }

    @GetMapping("/rewards/rules")
    public List<PlatformRewards.RuleRow> rewardRules(HttpServletRequest request) {
        authenticatedOwner(request);
        return administrationOfRewards.rules();
    }

    @PostMapping(value="/rewards/rules/{id}/end",consumes="application/json")
    public void endRewardRule(HttpServletRequest request,@PathVariable @Size(max=80) String id) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        administrationOfRewards.endRule(authenticatedOwner(request).getId(),id);
    }

    @PostMapping(value="/rewards/vouchers/issue",consumes="application/json")
    public int issueVouchers(HttpServletRequest request,@Valid @RequestBody PlatformRewards.Bulk batch) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        return administrationOfRewards.issue(authenticatedOwner(request).getId(),batch);
    }

    @PostMapping(value="/rewards/vouchers/{code}/revoke",consumes="application/json")
    public void revokeVoucher(HttpServletRequest request,@PathVariable @Size(max=48) String code,
            @Valid @RequestBody PlatformRewards.Revoke body) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        administrationOfRewards.revoke(authenticatedOwner(request).getId(),code,body);
    }

    @GetMapping("/rewards/settings")
    public List<Rewards.Rule> settings(HttpServletRequest request) {
        authenticatedOwner(request);
        return rewards.settings();
    }

    @GetMapping("/promotions")
    public RewardService.Report promotions(HttpServletRequest request) {
        authenticatedOwner(request);
        return campaigns.report(null);
    }

    @GetMapping("/promotions/offerings")
    public List<RewardService.Offering> offerings(HttpServletRequest request,@RequestParam long company) {
        authenticatedOwner(request);
        return campaigns.offerings(company);
    }

    @GetMapping("/promotions/targets")
    public List<RewardService.Target> targets(HttpServletRequest request,@RequestParam long company) {
        authenticatedOwner(request);
        return campaigns.targets(company);
    }

    @PostMapping(value="/promotions",consumes="application/json")
    public void createPromotion(HttpServletRequest request,@Valid @RequestBody RewardService.Create data) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        campaigns.create(null,authenticatedOwner(request).getId(),data);
    }

    @PostMapping(value="/promotions/{id}/enabled",consumes="application/json")
    public void enablePromotion(HttpServletRequest request,@PathVariable long id,@RequestBody boolean enabled) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        campaigns.enable(null,authenticatedOwner(request).getId(),id,enabled);
    }

    public PlatformController(PlatformRewards administrationOfRewards,Rewards rewards,RewardService campaigns, PasswordRecovery recovery, PlatformAdministration administration, SessionPolicy policy, UserRepository users, EntityManager em, PasswordEncoder encoder,
                              @Value("${WEBMALL_PLATFORM_OWNER_ID:0}") String ownerId,
                              @Value("${WEBMALL_PLATFORM_OWNER_EMAIL:}") String ownerEmail) {
        this.administrationOfRewards=administrationOfRewards;
        this.campaigns=campaigns;
        this.rewards=rewards;
        this.administration = administration;
        this.recovery = recovery;
        this.policy = policy;
        this.users = users;
        this.em = em;
        this.encoder = encoder;
        long configuredId;
        try {
            configuredId = Long.parseLong(ownerId.trim());
        } catch (NumberFormatException invalid) {
            LOG.error("Platform sign-in disabled. WEBMALL_PLATFORM_OWNER_ID must be a positive numeric user ID.");
            configuredId = 0;
        }
        this.ownerId = configuredId;
        this.ownerEmail = ownerEmail.trim();
    }

    public record Login(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 1024) String password) {
        @Override public String toString() { return "Login[redacted]"; }
    }

    public record RecoveryRequest(@NotBlank @Email @Size(max=254) String email) {}
    public record Reset(@NotBlank @jakarta.validation.constraints.Pattern(regexp="[A-Za-z0-9_-]{43}") String token,
                        @NotBlank @Size(max=1024) String password) {
        @Override public String toString() { return "Reset[redacted]"; }
    }

    @PostMapping(value="/forgot-password", consumes="application/json")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void forgot(HttpServletRequest request, @Valid @RequestBody RecoveryRequest body) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        recovery.requestPlatform(body.email(), this::owner);
    }

    @PostMapping(value="/reset-password", consumes="application/json")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(HttpServletRequest request, @Valid @RequestBody Reset body) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        recovery.resetPlatform(owner(), body.token(), body.password());
    }

    private record Principal(long id, long version, Instant expires) implements java.io.Serializable {}

    public record CompanyRow(Long id, String displayName, String legalName, String email, CompanyStatus status) {}
    public record BranchRow(Long id, Long companyId, String name, String code, BranchType type,
                            Boolean defaultBranch, String city, RecordStatus status) {}
    public record Directory(String owner, List<CompanyRow> companies, List<BranchRow> branches) {}

    @ModelAttribute
    void secure(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        if (!request.isSecure()) throw refused("HTTPS not detected. Check trusted proxy forwarding.");
    }

    private UnauthenticatedException refused(String reason) {
        // Fixed operator diagnostics only. Never include submitted values or session data.
        LOG.warn("Platform access refused: {}", reason);
        return new UnauthenticatedException();
    }

    private User owner() {
        if (ownerId <= 0) throw refused("Missing or invalid WEBMALL_PLATFORM_OWNER_ID.");
        if (ownerEmail.isBlank()) throw refused("Missing WEBMALL_PLATFORM_OWNER_EMAIL.");
        User user = users.findById(ownerId)
                .orElseThrow(() -> refused("Configured owner ID absent from connected database."));
        if (!ownerEmail.equalsIgnoreCase(user.getEmail()))
            throw refused("Configured owner email does not match configured user ID.");
        if (user.getStatus() != RecordStatus.ACTIVE || user.getPasswordHash() == null
                || user.getIdentityProviderId() != null)
            throw refused("Configured user is ineligible for local password login.");
        return user;
    }

    // One configured principal per deployment. Limit expensive password checks per instance.
    private Instant reset = Instant.EPOCH;
    private int attempts;

    private synchronized void throttle() {
        Instant now = Instant.now();
        if (!now.isBefore(reset)) {
            attempts = 0;
            reset = now.plusSeconds(60);
        }
        if (++attempts > 10) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
    }

    @PostMapping(value = "/login", consumes = "application/json")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void login(@Valid @RequestBody Login login, HttpServletRequest request) {
        throttle();
        User user = owner();
        if (!encoder.matches(login.password(), user.getPasswordHash()) || !ownerEmail.equalsIgnoreCase(login.email()))
            throw refused("Owner configuration verified. Submitted credentials did not match.");
        HttpSession previous = request.getSession(false);
        if (previous != null) previous.invalidate();
        HttpSession session = request.getSession(true);
        Instant expires = policy.start(session, "platform");
        session.setAttribute(PRINCIPAL, new Principal(user.getId(), user.getVersion(), expires));
    }

    @PostMapping(value="/activity", consumes="application/json")
    public SessionPolicy.Window activity(HttpServletRequest request) {
        authenticatedOwner(request);
        return policy.activity(request.getSession(false), "platform");
    }

    @GetMapping("/companies/{id}")
    public PlatformAdministration.Detail detail(@PathVariable long id, HttpServletRequest request) {
        authenticatedOwner(request);
        return administration.detail(id);
    }

    @PostMapping(value="/companies/{id}/licenses", consumes="application/json")
    public void license(@PathVariable long id, @Valid @RequestBody PlatformAdministration.Assignment change,
                        HttpServletRequest request) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        administration.assign(authenticatedOwner(request).getId(), id, change);
    }

    @PostMapping(value="/companies/{id}/governance", consumes="application/json")
    public void govern(@PathVariable long id, @Valid @RequestBody PlatformAdministration.Settings change,
                       HttpServletRequest request) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        administration.govern(authenticatedOwner(request).getId(), id, change);
    }

    @PostMapping(value="/companies/{id}/members/{member}", consumes="application/json")
    public void membership(@PathVariable long id, @PathVariable long member,
                           @Valid @RequestBody PlatformAdministration.Membership change, HttpServletRequest request) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        administration.membership(authenticatedOwner(request).getId(), id, member, change);
    }

    @GetMapping("/directory")
    @Transactional(readOnly = true)
    public Directory directory(HttpServletRequest request) {
        var user = authenticatedOwner(request);
        return new Directory(user.getFullName(),
                em.createQuery("select c.id,c.displayName,c.legalName,c.email,c.status from Company c order by c.displayName,c.id",
                        CompanyRow.class).getResultList(),
                em.createQuery("""
                        select b.id,b.companyId,b.name,b.code,b.type,b.defaultBranch,b.city,b.status
                        from Branch b order by b.name,b.id
                        """, BranchRow.class).getResultList());
    }

    private User authenticatedOwner(HttpServletRequest request) {
        var session = request.getSession(false);
        SessionPolicy.check(session);
        if (session == null || !(session.getAttribute(PRINCIPAL) instanceof Principal principal)
                || principal.id() != ownerId || !principal.expires().isAfter(Instant.now()))
            throw new UnauthenticatedException();
        var user = owner();
        if (principal.version() != user.getVersion()) throw new UnauthenticatedException();
        return user;
    }

    public record Flag(long post, String author, String text, String reason) {}
    @GetMapping("/community/reports")
    @Transactional(readOnly=true)
    public List<Flag> reports(HttpServletRequest request) {
        authenticatedOwner(request);
        List<?> rows=em.createNativeQuery("""
            select p.id,p.author,p.body,r.reason from social_report r join social_post p on p.id=r.post
            where r.decision is null order by r.created limit 100
            """).getResultList();
        return rows.stream().map(item -> {
            Object[] row=(Object[]) item;
            return new Flag(((Number)row[0]).longValue(),(String)row[1],(String)row[2],(String)row[3]);
        }).toList();
    }

    public record Decision(boolean remove) {}
    @PostMapping(value="/community/reports/{id}",consumes="application/json")
    @Transactional
    public void review(HttpServletRequest request,@PathVariable long id,@RequestBody Decision action) {
        com.webmall.identity.security.MerchantSessions.checkTransport(request);
        authenticatedOwner(request);
        String decision=action.remove() ? "removed" : "dismissed";
        int count=em.createNativeQuery("update social_report set decision=:decision where post=:id and decision is null")
                .setParameter("id",id).setParameter("decision",decision).executeUpdate();
        if (count==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (action.remove()) em.createNativeQuery("update social_post set removed=true where id=:id")
                .setParameter("id",id).executeUpdate();
        LOG.info("Community moderation owner={} post={} decision={}",ownerId,id,decision);
    }

    @PostMapping(value = "/logout", consumes = "application/json")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) session.invalidate();
    }
}
