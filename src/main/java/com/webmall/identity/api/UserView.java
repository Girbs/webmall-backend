package com.webmall.identity.api;

import com.webmall.shared.security.Role;

import java.time.Instant;
import java.util.List;

public record UserView(Long id, String email, String fullName, Role role, boolean active,
                       List<Long> locationIds, Instant createdAt, Long version) {
}
