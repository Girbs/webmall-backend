package com.webmall.company.api;

import com.webmall.company.domain.BusinessCategory;
import com.webmall.company.domain.CompanyStatus;
import com.webmall.company.domain.MerchantType;

import java.math.BigDecimal;
import java.time.Instant;

/** Read model of a company, shared with the portal and with other modules (read-only facts). */
public record CompanyView(Long id, String legalName, String displayName, MerchantType merchantType,
                           BusinessCategory businessCategory, String registrationNumber, String taxId,
                           String email, String phone, String website, String country, String currency,
                           String timezone, boolean pricesIncludeTax, BigDecimal defaultTaxRate,
                           boolean sellsOnline, boolean sellsInStore, boolean offersServices,
                           String storefrontSlug, boolean storefrontPublished, boolean directoryVisible, String tagline, String slogan,
                           String description, String logoUrl, String bannerKey, boolean hasLogo, String brandColor, CompanyStatus status,
                           String publicEmail, String publicPhone, String whatsapp, String portfolioUrl, Instant publishedAt,
                           Instant createdAt, Instant updatedAt, java.util.List<String> secondaryCategories, Long version) {
}
