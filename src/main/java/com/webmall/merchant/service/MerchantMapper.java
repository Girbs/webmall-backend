package com.webmall.merchant.service;

import com.webmall.merchant.api.MerchantView;
import com.webmall.merchant.api.UpdateMerchantRequest;
import com.webmall.merchant.domain.Merchant;

final class MerchantMapper {

    private MerchantMapper() {
    }

    static MerchantView toView(Merchant m) {
        return new MerchantView(m.getId(), m.getLegalName(), m.getDisplayName(), m.getMerchantType(),
                m.getBusinessCategory(), m.getRegistrationNumber(), m.getTaxId(), m.getEmail(), m.getPhone(),
                m.getWebsite(), m.getCountry(), m.getCurrency(), m.getTimezone(), m.isPricesIncludeTax(),
                m.getDefaultTaxRate(), m.isSellsOnline(), m.isSellsInStore(), m.isOffersServices(),
                m.getStorefrontSlug(), m.isStorefrontPublished(), m.getTagline(), m.getDescription(),
                m.getLogoUrl(), m.getBrandColor(), m.getStatus(), m.getCreatedAt(), m.getUpdatedAt(),
                m.getVersion());
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** Copies the editable business-settings fields from the request onto the entity. */
    static void applySettings(Merchant merchant, UpdateMerchantRequest request, String slug) {
        merchant.setLegalName(request.legalName().trim());
        merchant.setDisplayName(request.displayName().trim());
        merchant.setBusinessCategory(request.businessCategory());
        merchant.setRegistrationNumber(blankToNull(request.registrationNumber()));
        merchant.setTaxId(blankToNull(request.taxId()));
        merchant.setEmail(request.email().trim().toLowerCase());
        merchant.setPhone(blankToNull(request.phone()));
        merchant.setWebsite(blankToNull(request.website()));
        merchant.setCurrency(request.currency());
        merchant.setTimezone(request.timezone());
        merchant.setPricesIncludeTax(request.pricesIncludeTax());
        merchant.setDefaultTaxRate(request.defaultTaxRate());
        merchant.setSellsOnline(request.sellsOnline());
        merchant.setSellsInStore(request.sellsInStore());
        merchant.setOffersServices(request.offersServices());
        merchant.setStorefrontSlug(slug);
        merchant.setStorefrontPublished(request.storefrontPublished());
        merchant.setTagline(blankToNull(request.tagline()));
        merchant.setDescription(blankToNull(request.description()));
        merchant.setLogoUrl(blankToNull(request.logoUrl()));
        merchant.setBrandColor(blankToNull(request.brandColor()));
    }
}
