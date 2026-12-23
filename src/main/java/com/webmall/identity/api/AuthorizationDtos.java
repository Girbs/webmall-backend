package com.webmall.identity.api;

import com.webmall.shared.domain.RecordStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.Set;

/** Roles and custom permission sets share one small shape: a name, what they bundle, and optimistic-lock version. */
public final class AuthorizationDtos {

    private AuthorizationDtos() {
    }

    public record RoleRequest(@NotBlank @Size(max = 80) String name, @Size(max = 300) String description,
                              RecordStatus status, Set<Long> permissionSetIds, Long version) {
    }

    public record RoleView(Long id, String name, String description, RecordStatus status,
                           Set<Long> permissionSetIds, Instant updatedAt, Long version) {
    }

    public record PermissionSetRequest(@NotBlank @Size(max = 60) String name, @NotBlank @Size(max = 120) String label,
                                       @Size(max = 300) String description, RecordStatus status,
                                       Set<String> permissions, Long version) {
    }

    public record PermissionSetView(Long id, String name, String label, String description, boolean custom,
                                    String audience, RecordStatus status, Set<String> permissions,
                                    Instant updatedAt, Long version) {
    }

    public record PermissionView(String developerName, String label, String description, String module, String type) {
    }
}
