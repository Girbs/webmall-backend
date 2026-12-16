package com.webmall.identity.api;

import com.webmall.shared.security.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/** Create/update a merchant user. Email is fixed after creation; {@code version} is required on update. */
public record UserRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(max = 150) String fullName,
        @NotNull Role role,
        Boolean active,
        Set<Long> locationIds,
        Long version) {
}
