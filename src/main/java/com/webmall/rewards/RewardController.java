package com.webmall.rewards;

import com.webmall.shared.security.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/webmall/api/v1")
public class RewardController {
    private final Rewards rewards;
    private final com.webmall.identity.service.CustomerAccess access;

    public record Consent(@AssertTrue boolean acceptTerms) {}
    @PostMapping("/merchants/me/rewards/shopper")
    public void shopper(@Valid @RequestBody Consent consent) {
        access.shopperAccess(CompanyContextHolder.require().userId());
    }

    @GetMapping("/customers/me/rewards")
    public Rewards.Wallet mine() { return rewards.wallet(CustomerContextHolder.require().userId()); }

    @GetMapping("/merchants/me/rewards")
    public Rewards.Wallet personal() { return rewards.wallet(CompanyContextHolder.require().userId()); }

    public record Conversion(@NotNull java.util.UUID key,@NotNull @Pattern(regexp="[A-Z]{3}") String currency) {}
    @PostMapping("/customers/me/rewards/convert")
    public void convert(@Valid @RequestBody Conversion request) {
        rewards.convert(CustomerContextHolder.require().userId(),request.currency(),request.key());
    }
}
