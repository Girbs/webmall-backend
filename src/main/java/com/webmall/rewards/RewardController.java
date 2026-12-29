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
    private final RewardService campaigns;
    private final AccessPolicy policy;

    private CompanyContext merchant() {
        var ctx=policy.requireCompanyPermission(Permission.COMPANY_MANAGE);
        if(!ctx.features().contains("COMMERCE")) throw new com.webmall.shared.exception.BusinessRuleException("Commerce access required.");
        return ctx;
    }

    @GetMapping("/merchants/me/promotions")
    public RewardService.Report report() {
        var context=merchant();
        var report=campaigns.report(context.companyId());
        boolean orders=context.ownerPermissions().contains(Permission.ORDER_VIEW);
        boolean finance=orders && context.ownerPermissions().contains(Permission.PAYMENT_VIEW);
        return new RewardService.Report(report.rewards(),orders?report.transactions():java.util.List.of(),
                finance?report.settlements():java.util.List.of());
    }

    @GetMapping("/merchants/me/promotions/offerings")
    public java.util.List<RewardService.Offering> offerings() { return campaigns.offerings(merchant().companyId()); }

    @GetMapping("/merchants/me/promotions/targets")
    public java.util.List<RewardService.Target> targets() { policy.requireCompanyPermission(Permission.INVENTORY_VIEW);
        return campaigns.targets(merchant().companyId()); }

    @PostMapping("/merchants/me/promotions")
    public void create(@Valid @RequestBody RewardService.Create data) {
        var ctx=merchant();
        if(data.productId()!=null && data.offering().equals("PHYSICAL")) policy.requireCompanyPermission(Permission.INVENTORY_VIEW);
        campaigns.create(ctx.companyId(),ctx.userId(),data);
    }

    @PostMapping("/merchants/me/promotions/{id}/enabled")
    public void enable(@PathVariable long id,@RequestBody boolean enabled) {
        var ctx=merchant();
        campaigns.enable(ctx.companyId(),ctx.userId(),id,enabled);
    }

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
