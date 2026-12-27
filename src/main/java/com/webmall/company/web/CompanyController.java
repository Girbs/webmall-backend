package com.webmall.company.web;

import com.webmall.company.api.CompanyRegistrationView;
import com.webmall.company.api.CompanyView;
import com.webmall.company.api.RegisterCompanyRequest;
import com.webmall.company.api.UpdateCompanyRequest;
import com.webmall.company.service.CompanyService;
import com.webmall.company.repository.CompanyRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/webmall/api/v1/merchants")
public class CompanyController {
    private final com.webmall.rewards.Rewards rewards;

    private final CompanyService service;

    public CompanyController(com.webmall.rewards.Rewards rewards, CompanyService service) {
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
