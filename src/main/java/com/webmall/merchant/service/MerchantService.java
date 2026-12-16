package com.webmall.merchant.service;

import com.webmall.merchant.api.MerchantLookup;
import com.webmall.merchant.api.MerchantRegisteredEvent;
import com.webmall.merchant.api.MerchantView;
import com.webmall.merchant.api.RegisterMerchantRequest;
import com.webmall.merchant.api.UpdateMerchantRequest;
import com.webmall.merchant.domain.Merchant;
import com.webmall.merchant.repository.MerchantRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static com.webmall.merchant.service.MerchantMapper.applySettings;
import static com.webmall.merchant.service.MerchantMapper.blankToNull;
import static com.webmall.merchant.service.MerchantMapper.toView;

@Service
public class MerchantService implements MerchantLookup {

    private final MerchantRepository merchants;
    private final AccessPolicy accessPolicy;
    private final ApplicationEventPublisher events;

    public MerchantService(MerchantRepository merchants, AccessPolicy accessPolicy,
                           ApplicationEventPublisher events) {
        this.merchants = merchants;
        this.accessPolicy = accessPolicy;
        this.events = events;
    }

    /**
     * Onboarding. Saves the merchant and publishes {@link MerchantRegisteredEvent}; the default branch and the
     * owner user are created by listeners inside this same transaction (all-or-nothing).
     */
    @Transactional
    public MerchantView register(RegisterMerchantRequest request) {
        Merchant merchant = new Merchant();
        merchant.setLegalName(request.legalName().trim());
        merchant.setDisplayName(request.displayName().trim());
        merchant.setMerchantType(request.merchantType());
        merchant.setBusinessCategory(request.businessCategory());
        merchant.setRegistrationNumber(blankToNull(request.registrationNumber()));
        merchant.setTaxId(blankToNull(request.taxId()));
        merchant.setEmail(request.email().trim().toLowerCase());
        merchant.setPhone(blankToNull(request.phone()));
        merchant.setCountry(request.country());
        merchant.setCurrency(request.currency());
        merchant.setTimezone(request.timezone());
        merchant.setDefaultTaxRate(BigDecimal.ZERO);
        merchant.setSellsOnline(request.sellsOnline());
        merchant.setSellsInStore(request.sellsInStore());
        merchant.setOffersServices(request.offersServices());
        Merchant saved = merchants.save(merchant);

        events.publishEvent(new MerchantRegisteredEvent(saved.getId(), saved.getDisplayName(),
                saved.getMerchantType(), saved.getBusinessCategory(), saved.getCountry(), saved.getEmail(),
                saved.getPhone(), request.ownerFullName().trim(), request.ownerEmail().trim().toLowerCase()));
        return toView(saved);
    }

    @Transactional(readOnly = true)
    public MerchantView getCurrent() {
        MerchantContext context = accessPolicy.requirePermission(Permission.MERCHANT_VIEW);
        return toView(load(context.merchantId()));
    }

    /** Facts about a merchant for other modules; the caller is responsible for tenant checks. */
    @Override
    @Transactional(readOnly = true)
    public MerchantView getView(Long merchantId) {
        return toView(load(merchantId));
    }

    @Transactional
    public MerchantView updateCurrent(UpdateMerchantRequest request) {
        MerchantContext context = accessPolicy.requirePermission(Permission.MERCHANT_MANAGE);
        Merchant merchant = load(context.merchantId());
        if (!request.version().equals(merchant.getVersion())) {
            throw new BusinessRuleException("The business profile was changed by someone else. Reload and retry.");
        }
        String slug = blankToNull(request.storefrontSlug());
        if (slug != null && merchants.existsByStorefrontSlugAndIdNot(slug, merchant.getId())) {
            throw new BusinessRuleException("The storefront address '" + slug + "' is already taken");
        }
        if (request.storefrontPublished() && slug == null) {
            throw new BusinessRuleException("Set a storefront address before publishing the storefront");
        }
        applySettings(merchant, request, slug);
        return toView(merchants.saveAndFlush(merchant));
    }

    private Merchant load(Long id) {
        return merchants.findById(id).orElseThrow(() -> new NotFoundException("Merchant", id));
    }
}
