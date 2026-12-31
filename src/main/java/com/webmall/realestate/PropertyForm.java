package com.webmall.realestate;

import com.webmall.shared.exception.BusinessRuleException;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** What a broker submits to create or edit a property. Draft listings may leave the type-specific fields empty. */
public record PropertyForm(
        @NotBlank @Size(max = 60) @Pattern(regexp = "[A-Za-z0-9._-]+", message = "letters, digits, . - and _ only") String reference,
        @NotBlank @Size(max = 200) String title,
        @Size(max = 2000) String description,
        @NotNull Long categoryId,
        @NotNull @Pattern(regexp = "SALE|RENT|LEASE|SHORT_TERM|VACATION") String transactionType,
        @Pattern(regexp = "NIGHT|WEEK|MONTH|YEAR") String rentPeriod,
        @NotNull @PositiveOrZero @Digits(integer = 15, fraction = 2) BigDecimal price,
        boolean negotiable, Long brokerId,
        @NotBlank @Pattern(regexp = "[A-Z]{2}", message = "use the two-letter country code") String country,
        @Size(max = 80) String region, @NotBlank @Size(max = 80) String city, @Size(max = 80) String neighborhood,
        @Size(max = 200) String addressLine, @Size(max = 20) String postalCode, boolean showAddress,
        @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude, @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
        @Min(0) @Max(99) Integer bedrooms, @DecimalMin("0") @DecimalMax("99") BigDecimal bathrooms,
        @Positive BigDecimal livingArea, @Positive BigDecimal landArea, @Pattern(regexp = "SQM|SQFT") String areaUnit,
        @Min(0) @Max(200) Integer floors, @Min(0) @Max(999) Integer parking, @Min(1000) @Max(2200) Integer yearBuilt,
        @Pattern(regexp = "FURNISHED|PARTLY|UNFURNISHED") String furnished,
        @Pattern(regexp = "NEW|EXCELLENT|GOOD|TO_RENOVATE") String conditionState,
        LocalDate availableFrom, @PositiveOrZero BigDecimal annualTax, @PositiveOrZero BigDecimal monthlyFees,
        @Size(max = 500) String videoUrl, @Size(max = 500) String tourUrl,
        @Size(max = 16) Set<String> amenities, Long version) {

    public static final Set<String> AMENITIES = Set.of("POOL", "GARAGE", "GARDEN", "BALCONY", "ELEVATOR", "AIR_CONDITIONING",
            "HEATING", "FIREPLACE", "SECURITY", "GYM", "LAUNDRY", "STORAGE", "WATERFRONT", "ACCESSIBLE", "PETS_ALLOWED", "INTERNET");

    /** The type-specific values the rules apply to, keyed by the names the Merchant Portal form uses. */
    Map<String, Object> specifications() {
        var values = new HashMap<String, Object>();
        values.put("bedrooms", bedrooms);
        values.put("bathrooms", bathrooms);
        values.put("livingArea", livingArea);
        values.put("landArea", landArea);
        values.put("floors", floors);
        values.put("yearBuilt", yearBuilt);
        values.put("furnished", furnished);
        values.put("conditionState", conditionState);
        return values;
    }

    /** Checks the rules that depend on several fields together; the group comes from the chosen category. */
    void check(PropertyRules.Rule rule) {
        PropertyRules.rejectHidden(rule, specifications());
        if ("SALE".equals(transactionType) == (rentPeriod != null))
            throw new BusinessRuleException("SALE has no rental frequency; every other transaction type needs one");
        if ((latitude == null) != (longitude == null))
            throw new BusinessRuleException("Enter both latitude and longitude, or neither");
        for (String link : new String[]{videoUrl, tourUrl}) {
            if (link != null && !link.isBlank() && !link.matches("https://[A-Za-z0-9.-]+(:[0-9]+)?(/\\S*)?"))
                throw new BusinessRuleException("Media links must be HTTPS addresses");
        }
        if (amenities != null && !AMENITIES.containsAll(amenities)) throw new BusinessRuleException("Unknown amenity");
    }

    static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
