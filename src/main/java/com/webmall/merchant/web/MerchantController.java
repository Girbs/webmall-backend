package com.webmall.merchant.web;

import com.webmall.merchant.api.MerchantRegistrationView;
import com.webmall.merchant.api.MerchantView;
import com.webmall.merchant.api.RegisterMerchantRequest;
import com.webmall.merchant.api.UpdateMerchantRequest;
import com.webmall.merchant.service.MerchantService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/webmall/api/v1/merchants")
public class MerchantController {

    private final MerchantService service;

    public MerchantController(MerchantService service) {
        this.service = service;
    }

    /** Public onboarding: creates the merchant, its default branch and its owner account (idempotent, see service). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MerchantRegistrationView register(@Valid @RequestBody RegisterMerchantRequest request) {
        return service.register(request);
    }

    /** The merchant of the authenticated user - the id is never taken from the URL. */
    @GetMapping("/me")
    public MerchantView current() {
        return service.getCurrent();
    }

    @PutMapping("/me")
    public MerchantView update(@Valid @RequestBody UpdateMerchantRequest request) {
        return service.updateCurrent(request);
    }
}
