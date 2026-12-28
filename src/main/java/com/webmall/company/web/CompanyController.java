package com.webmall.company.web;

import com.webmall.company.api.CompanyRegistrationView;
import com.webmall.company.api.CompanyView;
import com.webmall.company.api.RegisterCompanyRequest;
import com.webmall.company.api.UpdateCompanyRequest;
import com.webmall.company.service.CompanyService;
import com.webmall.company.repository.CompanyRepository;
import com.webmall.company.domain.BusinessCategory;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/webmall/api/v1/merchants")
public class CompanyController {
    private final com.webmall.rewards.Rewards rewards;

    private final CompanyService service;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public record Governance(boolean verified, @jakarta.validation.constraints.NotNull
            java.util.Set<@jakarta.validation.constraints.NotNull BusinessCategory> categories) {}

    @PostMapping("/governance")
    @org.springframework.transaction.annotation.Transactional
    public void govern(@RequestHeader("X-Salesforce-Account") String account,
                       @RequestHeader("X-Salesforce-Contact") String contact,
                       @Valid @RequestBody Governance data) {
        validateIds(account, contact);
        var tenant=jdbc.queryForList("""
            select company_id from company_user where salesforce_account_id=? and salesforce_contact_id=? for update
            """, Long.class, account, contact);
        if (tenant.size()!=1) throw new com.webmall.shared.exception.BusinessRuleException("Unknown business");
        service.govern(tenant.get(0),data.verified(),data.categories());
    }

    public record LicenseChange(@jakarta.validation.constraints.NotBlank String code,
            @jakarta.validation.constraints.NotNull java.time.Instant startAt, java.time.Instant endAt,
            @jakarta.validation.constraints.Pattern(regexp="ACTIVE|SUSPENDED|REVOKED")
            @jakarta.validation.constraints.NotNull String status) {}

    @PostMapping("/licenses")
    @org.springframework.transaction.annotation.Transactional
    public void license(@RequestHeader("X-Salesforce-Account") String account,
                        @RequestHeader("X-Salesforce-Contact") String contact,
                        @Valid @RequestBody LicenseChange change) {
        validateIds(account, contact);
        if (change.endAt()!=null && !change.endAt().isAfter(change.startAt()))
            throw new com.webmall.shared.exception.BusinessRuleException("License expiry must follow its start");
        var tenant = jdbc.queryForList("""
            select company_id from company_user where salesforce_account_id=? and salesforce_contact_id=? for update
            """, Long.class, account, contact);
        var license = jdbc.queryForList("select id from license where code=? and active", Long.class, change.code());
        if (tenant.size()!=1 || license.size()!=1)
            throw new com.webmall.shared.exception.BusinessRuleException("Unknown assignment");
        var start = java.sql.Timestamp.from(change.startAt());
        var end = change.endAt()==null ? null : java.sql.Timestamp.from(change.endAt());
        if (jdbc.update("update company_license set status=?,start_at=?,end_at=? where company_id=? and license_id=?",
                change.status(),start,end,tenant.get(0),license.get(0))==0)
            jdbc.update("insert into company_license(company_id,license_id,status,start_at,end_at) values(?,?,?,?,?)",
                    tenant.get(0),license.get(0),change.status(),start,end);
    }

    public CompanyController(com.webmall.rewards.Rewards rewards, CompanyService service, org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.rewards=rewards;
        this.service = service;
    }

    @PostMapping("/reward-report")
    public com.webmall.rewards.Rewards.Report rewardReport() {
        return rewards.report();
    }

    @PostMapping("/reward-rules")
    public void publish(@Valid @RequestBody com.webmall.rewards.Rewards.Rule rule) {
        rewards.publish(rule);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CompanyRegistrationView register(@Valid @RequestBody RegisterCompanyRequest request,
            @RequestHeader("X-Salesforce-Account") String account,
            @RequestHeader("X-Salesforce-Contact") String contact,
            @RequestHeader(value = "X-Replace-Invitation", required = false) Long replace) {
        validateIds(account, contact);
        return service.provision(request, account, contact, replace);
    }

    @PostMapping("/invitations/status")
    public CompanyRegistrationView status(@RequestHeader("X-Salesforce-Account") String account,
                                          @RequestHeader("X-Salesforce-Contact") String contact) {
        validateIds(account, contact);
        return service.invitationStatus(account, contact);
    }

    @PostMapping("/invitations/revoke")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@RequestHeader("X-Salesforce-Account") String account,
                       @RequestHeader("X-Salesforce-Contact") String contact,
                       @RequestHeader("X-Replace-Invitation") long version) {
        validateIds(account, contact);
        service.revoke(account, contact, version);
    }

    private static void validateIds(String account, String contact) {
        if (!account.matches("001[A-Za-z0-9]{15}") || !contact.matches("003[A-Za-z0-9]{15}"))
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    /** The company of the authenticated user - the id is never taken from the URL. */
    @GetMapping("/me")
    public CompanyView current() {
        return service.getCurrent();
    }

    @GetMapping("/me/banner")
    public java.util.Map<String,String> banner() {
        return service.banner();
    }

    @GetMapping("/me/setup")
    public CompanyRepository.SetupProgress setup() {
        return service.setupProgress();
    }

    @PutMapping("/me")
    public CompanyView update(@Valid @RequestBody UpdateCompanyRequest request) {
        return service.updateCurrent(request);
    }
}
