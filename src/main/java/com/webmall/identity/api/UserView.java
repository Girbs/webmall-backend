package com.webmall.identity.api;

import com.webmall.shared.domain.RecordStatus;

import java.time.Instant;
import java.util.List;

/** An employee as the portal sees them. The activation token is deliberately not part of any view. */
public record UserView(Long id, String email, String fullName, String phone, boolean owner, RecordStatus status,
                       List<Assignment> assignments, Instant createdAt, Long version) {

    public record Assignment(Long branchId, Long roleId, String roleName, RecordStatus status) {
    }
}
