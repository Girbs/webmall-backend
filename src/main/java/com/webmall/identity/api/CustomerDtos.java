package com.webmall.identity.api;

import com.webmall.shared.domain.RecordStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.Set;

/** Request and view shapes of the customer API. */
public final class CustomerDtos {

    private CustomerDtos() {
    }

    public record RegisterCustomerRequest(@NotBlank @Email @Size(max = 254) String email,
                                          @NotBlank @Size(max = 150) String fullName,
                                          @Size(max = 40) String phone) {
    }

    /** Name and phone of the signed-in customer; {@code version} is the one the view returned. */
    public record UpdateCustomerRequest(@NotBlank @Size(max = 150) String fullName, @Size(max = 40) String phone,
                                        @NotNull Long version) {
    }

    public record CustomerView(Long id, Long userId, String email, String fullName, String phone, RecordStatus status,
                               Set<String> permissions, Instant createdAt, Long version) {
    }

    public record AddressRequest(@NotBlank @Size(max = 60) String label,
                                 @NotBlank @Size(max = 150) String recipientName,
                                 @Size(max = 40) String phone,
                                 @NotBlank @Size(max = 200) String addressLine1,
                                 @Size(max = 200) String addressLine2,
                                 @NotBlank @Size(max = 100) String city,
                                 @Size(max = 100) String region,
                                 @NotBlank @Size(max = 20) String postalCode,
                                 @NotBlank @Pattern(regexp = "[A-Z]{2}", message = "must be an ISO 3166 alpha-2 code")
                                 String country,
                                 boolean defaultAddress,
                                 RecordStatus status,
                                 Long version) {
    }

    public record AddressView(Long id, String label, String recipientName, String phone, String addressLine1,
                              String addressLine2, String city, String region, String postalCode, String country,
                              boolean defaultAddress, RecordStatus status, Instant updatedAt, Long version) {
    }
}
