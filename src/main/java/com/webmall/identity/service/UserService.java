package com.webmall.identity.service;

import com.webmall.identity.api.UserRequest;
import com.webmall.identity.api.UserView;
import com.webmall.identity.domain.MerchantUser;
import com.webmall.identity.repository.MerchantUserRepository;
import com.webmall.location.api.LocationLookup;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import com.webmall.shared.security.Role;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class UserService {

    private final MerchantUserRepository users;
    private final LocationLookup locationLookup;
    private final AccessPolicy accessPolicy;

    public UserService(MerchantUserRepository users, LocationLookup locationLookup, AccessPolicy accessPolicy) {
        this.users = users;
        this.locationLookup = locationLookup;
        this.accessPolicy = accessPolicy;
    }

    /** Owners see everyone; managers only people who work in at least one of their own locations. */
    @Transactional(readOnly = true)
    public List<UserView> list() {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.USER_VIEW);
        return users.findByMerchantIdOrderByFullNameAsc(ctx.merchantId()).stream()
                .filter(u -> ctx.isOwner() || u.getLocationIds().stream().anyMatch(ctx.locationIds()::contains))
                .map(UserService::toView).toList();
    }

    @Transactional
    public UserView create(UserRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.USER_MANAGE);
        String email = request.email().trim().toLowerCase();
        if (users.existsByEmailIgnoreCase(email)) {
            throw new BusinessRuleException("The email " + email + " is already registered");
        }
        MerchantUser user = new MerchantUser();
        user.setMerchantId(ctx.merchantId());
        user.setEmail(email);
        user.setFullName(request.fullName().trim());
        user.setRole(request.role());
        user.setActive(request.active() == null || request.active());
        user.setLocationIds(validatedLocations(ctx.merchantId(), request.role(), request.locationIds()));
        return toView(users.save(user));
    }

    @Transactional
    public UserView update(Long id, UserRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.USER_MANAGE);
        MerchantUser user = users.findByIdAndMerchantId(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("User", id));
        if (request.version() == null || !request.version().equals(user.getVersion())) {
            throw new BusinessRuleException("This user was changed by someone else. Reload and retry.");
        }
        boolean active = request.active() == null ? user.isActive() : request.active();
        guardOwnership(ctx, user, request.role(), active);
        user.setFullName(request.fullName().trim());
        user.setRole(request.role());
        user.setActive(active);
        user.setLocationIds(validatedLocations(ctx.merchantId(), request.role(), request.locationIds()));
        return toView(users.saveAndFlush(user));
    }

    /** Never lock the enterprise out: keep one active owner, and nobody may deactivate or demote themselves. */
    private void guardOwnership(MerchantContext ctx, MerchantUser user, Role newRole, boolean newActive) {
        boolean losesOwnerAccess = user.getRole() == Role.OWNER && user.isActive()
                && (newRole != Role.OWNER || !newActive);
        if (!losesOwnerAccess) {
            return;
        }
        if (user.getId().equals(ctx.userId())) {
            throw new BusinessRuleException("You cannot remove your own owner access");
        }
        if (users.countByMerchantIdAndRoleAndActiveTrue(ctx.merchantId(), Role.OWNER) <= 1) {
            throw new BusinessRuleException("The enterprise must keep at least one active owner");
        }
    }

    /** Owners work everywhere (no assignments stored); managers and staff need 1+ locations of this merchant. */
    private Set<Long> validatedLocations(Long merchantId, Role role, Set<Long> requested) {
        if (role == Role.OWNER) {
            return new HashSet<>();
        }
        Set<Long> ids = requested == null ? Set.of() : requested;
        if (ids.isEmpty()) {
            throw new BusinessRuleException("Assign at least one location to a " + role.name().toLowerCase());
        }
        if (locationLookup.findAll(merchantId, ids).size() != ids.size()) {
            throw new BusinessRuleException("One or more locations do not belong to this enterprise");
        }
        return new HashSet<>(ids);
    }

    private static UserView toView(MerchantUser u) {
        return new UserView(u.getId(), u.getEmail(), u.getFullName(), u.getRole(), u.isActive(),
                u.getLocationIds().stream().sorted().toList(), u.getCreatedAt(), u.getVersion());
    }
}
