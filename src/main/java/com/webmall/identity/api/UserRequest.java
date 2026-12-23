package com.webmall.identity.api;

import com.webmall.shared.domain.RecordStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Create/update an employee. The email identifies the person and is fixed once the person exists; {@code version} is
 * required on update. {@code assignments} is the set of branches the employee works in, each with the role held there.
 */
public record UserRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(max = 150) String fullName,
        @Size(max = 40) String phone,
        RecordStatus status,
        @Valid List<Assignment> assignments,
        Long version) {

    public record Assignment(@NotNull Long branchId, @NotNull Long roleId) {
    }
}
