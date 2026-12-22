package com.webmall.company.web;

import com.webmall.company.api.CompanyRegistrationView;
import com.webmall.company.api.CompanyView;
import com.webmall.company.api.RegisterCompanyRequest;
import com.webmall.company.api.UpdateCompanyRequest;
import com.webmall.company.service.CompanyService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/webmall/api/v1/merchants")
public class CompanyController {

    private final CompanyService service;

    public CompanyController(CompanyService service) {
        this.service = service;
    }

    /** Public onboarding: creates the company, its default branch and its owner account (idempotent, see service). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CompanyRegistrationView register(@Valid @RequestBody RegisterCompanyRequest request) {
        return service.register(request);
    }

    /** The company of the authenticated user - the id is never taken from the URL. */
    @GetMapping("/me")
    public CompanyView current() {
        return service.getCurrent();
    }

    @PutMapping("/me")
    public CompanyView update(@Valid @RequestBody UpdateCompanyRequest request) {
        return service.updateCurrent(request);
    }
}
