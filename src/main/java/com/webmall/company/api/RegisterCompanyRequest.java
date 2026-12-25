package com.webmall.company.api;

import com.webmall.company.domain.BusinessCategory;
import com.webmall.company.domain.MerchantType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Onboarding request: creates the company, its default branch and its owner in one transaction. */
public record RegisterCompanyRequest(
        @NotBlank @Size(max = 200) String legalName,
        @NotBlank @Size(max = 150) String displayName,
        @NotNull MerchantType merchantType,
        @NotNull BusinessCategory businessCategory,
        @Size(max = 60) String registrationNumber,
        @Size(max = 60) String taxId,
        @NotBlank @Email @Size(max = 254) String email,
        @Size(max = 40) String phone,
        @NotBlank @Pattern(regexp = "[A-Z]{2}", message = "must be an ISO 3166 alpha-2 code, e.g. CA") String country,
        @NotBlank @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO 4217 code, e.g. CAD") String currency,
        @NotBlank @Size(max = 60) String timezone,
        boolean sellsOnline,
        boolean sellsInStore,
        boolean offersServices,
        @NotBlank @Size(max = 150) String ownerFullName,
        @NotBlank @Email @Size(max = 254) String ownerEmail) {

    @AssertTrue(message = "owner first and last names may each contain at most 75 characters")
    public boolean isOwnerNameSupported() {
        if (ownerFullName == null) return true;
        String[] parts = ownerFullName.trim().split(" ", 2);
        return parts[0].length() <= 75 && (parts.length == 1 || parts[1].trim().length() <= 75);
    }

    @AssertTrue(message = "select at least one sales channel")
    public boolean isAnyChannelSelected() {
        return sellsOnline || sellsInStore || offersServices;
    }
}
