package com.webmall.company.service;

import com.webmall.company.api.CompanyView;
import com.webmall.company.api.UpdateCompanyRequest;
import com.webmall.company.domain.Company;

final class CompanyMapper {

    private CompanyMapper() {
    }

    static CompanyView toView(Company m, java.util.List<String> secondary) {
        return new CompanyView(m.getId(), m.getLegalName(), m.getDisplayName(), m.getMerchantType(),
                m.getBusinessCategory(), m.getRegistrationNumber(), m.getTaxId(), m.getEmail(), m.getPhone(),
                m.getWebsite(), m.getCountry(), m.getCurrency(), m.getTimezone(), m.isPricesIncludeTax(),
                m.getDefaultTaxRate(), m.isSellsOnline(), m.isSellsInStore(), m.isOffersServices(),
                m.getStorefrontSlug(), m.isStorefrontPublished(), m.isDirectoryVisible(), m.getTagline(), m.getSlogan(), m.getDescription(),
                m.getLogoUrl(), StorefrontBanner.identifier(m.getBannerKey()), m.getLogoKey() != null, m.getBrandColor(), m.getStatus(), m.getPublicEmail(), m.getPublicPhone(), m.getWhatsapp(), m.getPortfolioUrl(), m.getPublishedAt(), m.getCreatedAt(), m.getUpdatedAt(),
                secondary, m.getVersion());
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** Copies the editable business-settings fields from the request onto the entity. */
    static void applySettings(Company company, UpdateCompanyRequest request, String slug) {
        company.setLegalName(request.legalName().trim());
        company.setDisplayName(request.displayName().trim());
        company.setBusinessCategory(request.businessCategory());
        company.setRegistrationNumber(blankToNull(request.registrationNumber()));
        company.setTaxId(blankToNull(request.taxId()));
        company.setEmail(request.email().trim().toLowerCase());
        company.setPhone(blankToNull(request.phone()));
        company.setWebsite(blankToNull(request.website()));
        company.setCurrency(request.currency());
        company.setTimezone(request.timezone());
        company.setPricesIncludeTax(request.pricesIncludeTax());
        company.setDefaultTaxRate(request.defaultTaxRate());
        company.setSellsOnline(request.sellsOnline());
        company.setSellsInStore(request.sellsInStore());
        company.setOffersServices(request.offersServices());
        company.setStorefrontSlug(slug);
        company.setPublicEmail(blankToNull(request.publicEmail()));
        company.setPublicPhone(blankToNull(request.publicPhone()));
        company.setWhatsapp(blankToNull(request.whatsapp()));
        company.setPortfolioUrl(blankToNull(request.portfolioUrl()));
        if (request.storefrontPublished() && company.getPublishedAt() == null) company.setPublishedAt(java.time.Instant.now());
        company.setDirectoryVisible(request.directoryVisible());
        company.setStorefrontPublished(request.storefrontPublished());
        company.setTagline(blankToNull(request.tagline()));
        if (request.slogan() != null) company.setSlogan(blankToNull(request.slogan()));
        company.setDescription(blankToNull(request.description()));
        company.setLogoUrl(blankToNull(request.logoUrl()));
        company.setBrandColor(blankToNull(request.brandColor()));
    }
}
