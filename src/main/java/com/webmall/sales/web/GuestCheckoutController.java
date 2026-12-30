package com.webmall.sales.web;

import com.webmall.identity.service.Acquisition;
import com.webmall.identity.service.CustomerAccess;
import com.webmall.identity.security.MerchantSessions;
import com.webmall.sales.api.OrderDtos.*;
import com.webmall.sales.service.CustomerOrderService;
import com.webmall.sales.service.PromotionCheckout;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/webmall/api/v1/customers/guest")
public class GuestCheckoutController {
    private final PromotionCheckout promotions;
    private final CustomerOrderService orders;
    private final Acquisition acquisition;
    private final CustomerAccess access;

    @ModelAttribute
    void secure(HttpServletRequest request, HttpServletResponse response) {
        MerchantSessions.checkTransport(request);
        access.limitSource(request.getRemoteAddr());
        response.setHeader("Cache-Control","no-store");
    }

    public record Contact(@NotBlank @Size(max=74) String firstName,@NotBlank @Size(max=75) String lastName,
                          @NotBlank @Email @Size(max=254) String email,@Size(max=40) String phone,
                          @NotBlank @Size(max=200) String addressLine1,@Size(max=200) String addressLine2,
                          @NotBlank @Size(max=100) String city,@Size(max=100) String region,
                          @NotBlank @Size(max=20) String postalCode,@NotNull @Pattern(regexp="[A-Z]{2}") String country,
                          boolean consent,@Size(max=36) String referral) {
        public String name() { return firstName.trim()+" "+lastName.trim(); }
    }
    public record Preview(@NotNull @Valid Contact contact,@NotNull @Valid Basket basket) {}
    public record Purchase(@NotNull @Valid Contact contact,@NotNull @Size(min=1,max=25) List<@Valid @NotNull Confirmation> orders,
                           @NotNull @Pattern(regexp="[a-f0-9-]{36}") String key) {}
    public record Proof(@NotNull @Pattern(regexp="[A-Za-z0-9_-]{43}") String token) {}
    public record Activation(@NotNull @Pattern(regexp="[A-Za-z0-9_-]{43}") String token,
                             @NotBlank @Size(max=75) String firstName,@NotBlank @Size(max=75) String lastName,
                             @NotBlank @Size(min=8,max=256) String password,@AssertTrue boolean acceptTerms) {}

    @GetMapping("/pickup")
    public List<com.webmall.sales.service.OrderActivity.Pickup> pickup(@RequestParam String merchant) {
        return orders.pickupLocations(merchant);
    }

    @PostMapping("/quote")
    public Quote quote(@Valid @RequestBody Preview data) { return orders.guestQuote(data); }
    public record Promo(@NotNull @Valid Contact contact,@NotNull @Valid PromotionCheckout.Request checkout,
                        @NotNull @Pattern(regexp="[a-f0-9-]{36}") String key) {}
    @PostMapping("/promotions")
    public PromotionCheckout.Result promotions(@Valid @RequestBody Promo data,HttpServletRequest request) {
        // A guest has no account to count against, so code checks are counted per source address (audit F-06).
        access.limitCodes("source:"+request.getRemoteAddr());
        if(data.checkout.approved()!=null) access.limit("guest:"+data.contact.email().toLowerCase(java.util.Locale.ROOT));
        return promotions.guest(data.checkout,data.contact,data.key);
    }

    @PostMapping("/confirm")
    public void confirm(@Valid @RequestBody Purchase data) {
        access.limit("guest:"+data.contact().email().toLowerCase(java.util.Locale.ROOT));
        orders.guestConfirm(data);
    }
    @PostMapping("/track")
    public List<CustomerOrderView> track(@Valid @RequestBody Proof data) { return orders.track(data.token()); }
    @PostMapping("/invite")
    public void invite(@Valid @RequestBody Proof data) { acquisition.request(data.token()); }
    public record PhoneEmail(@NotNull @Pattern(regexp="[A-Za-z0-9_-]{43}") String token,
                             @NotBlank @Email @Size(max=254) String email) {}
    @PostMapping("/email")
    public void email(@Valid @RequestBody PhoneEmail data) { acquisition.verifyEmail(data.token(),data.email()); }

    @PostMapping("/activate")
    public void activate(@Valid @RequestBody Activation data) {
        acquisition.activate(data.token(),data.firstName(),data.lastName(),data.password());
    }
}
