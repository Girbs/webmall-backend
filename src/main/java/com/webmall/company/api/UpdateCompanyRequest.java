package com.webmall.company.api;

import com.webmall.company.domain.BusinessCategory;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Business-settings update. {@code version} guards against two people overwriting each other's changes. */
public record UpdateCompanyRequest(
        @NotBlank @Size(max = 200) String legalName,
        @NotBlank @Size(max = 150) String displayName,
        @NotNull BusinessCategory businessCategory,
        @Size(max = 60) String registrationNumber,
        @Size(max = 60) String taxId,
        @NotBlank @Email @Size(max = 254) String email,
        @Size(max = 40) String phone,
        @Size(max = 255) String website,
        @NotBlank @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO 4217 code, e.g. CAD") String currency,
        @NotBlank @Size(max = 60) String timezone,
        boolean pricesIncludeTax,
        @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal defaultTaxRate,
        boolean sellsOnline,
        boolean sellsInStore,
        boolean offersServices,
        @Pattern(regexp = "[a-z0-9]+(-[a-z0-9]+)*", message = "use lowercase letters, digits and hyphens")
        @Size(max = 80) String storefrontSlug,
        boolean storefrontPublished, boolean directoryVisible,
        @Size(max = 200) String tagline,
        @Size(max = 200) String slogan,
        @Size(max = 2000) String description,
        @Size(max = 500) String logoUrl,
        @Size(max = 700000) String bannerImage,
        @Size(max = 700000) String logoImage,
        @Pattern(regexp = "#[0-9a-fA-F]{6}", message = "must look like #f97717") String brandColor,
        @Email @Size(max=254) String publicEmail,
        @Size(max=40) @Pattern(regexp="[+0-9() .-]*") String publicPhone,
        @Pattern(regexp="[1-9][0-9]{6,14}") String whatsapp,
        @Size(max=500) @Pattern(regexp="https://[^\\s]+") String portfolioUrl,
        java.util.Set<@NotNull BusinessCategory> secondaryCategories,
        @NotNull Long version) {
}
