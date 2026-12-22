package com.webmall.identity.service;

import com.webmall.identity.api.UserRequest;
import com.webmall.identity.api.UserView;
import com.webmall.identity.domain.CompanyUser;
import com.webmall.identity.domain.CompanyUserStatus;
import com.webmall.identity.domain.PermissionSet;
import com.webmall.identity.domain.User;
import com.webmall.identity.repository.CompanyUserRepository;
import com.webmall.identity.repository.PermissionSetRepository;
import com.webmall.identity.repository.UserRepository;
import com.webmall.branch.api.BranchLookup;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.Permission;
import com.webmall.shared.security.Role;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The people of the signed-in company. A team member is a {@link User} (the person) plus a {@link CompanyUser}
 * (the membership); the API id of a team member is the id of the person.
 */
@Service
public class UserService {

    private final UserRepository people;
    private final CompanyUserRepository memberships;
    private final PermissionSetRepository permissionSets;
    private final BranchLookup branchLookup;
    private final AccessPolicy accessPolicy;

    public UserService(UserRepository people, CompanyUserRepository memberships,
                       PermissionSetRepository permissionSets, BranchLookup branchLookup, AccessPolicy accessPolicy) {
        this.people = people;
        this.memberships = memberships;
        this.permissionSets = permissionSets;
        this.branchLookup = branchLookup;
        this.accessPolicy = accessPolicy;
    }

    /** Owners see everyone; managers only people who work in at least one of their own branches. */
    @Transactional(readOnly = true)
    public List<UserView> list() {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.USER_VIEW);
        return memberships.findByCompanyIdOrderByUserFullNameAsc(ctx.companyId()).stream()
                .filter(m -> m.portalRole().isPresent())
                .filter(m -> ctx.isOwner() || m.getBranchIds().stream().anyMatch(ctx.branchIds()::contains))
                .map(UserService::toView).toList();
    }

    @Transactional
    public UserView create(UserRequest request) {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.USER_MANAGE);
        String email = request.email().trim().toLowerCase();
        if (people.existsByEmailIgnoreCase(email)) {
            throw new BusinessRuleException("The email " + email + " is already registered");
        }
        Set<Long> branchIds = validatedBranches(ctx.companyId(), request.role(), request.branchIds());

        User person = new User();
        person.setEmail(email);
        person.setFullName(request.fullName().trim());
        person = people.save(person);

        CompanyUser membership = new CompanyUser();
        membership.setUser(person);
        membership.setCompanyId(ctx.companyId());
        membership.setPermissionSet(permissionSetOf(request.role()));
        membership.setActive(request.active() == null || request.active());
        membership.assignBranches(branchIds);
        return toView(memberships.save(membership));
    }

    @Transactional
    public UserView update(Long id, UserRequest request) {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.USER_MANAGE);
        CompanyUser membership = teamMember(ctx.companyId(), id);
        if (request.version() == null || !request.version().equals(membership.revision())) {
            throw new BusinessRuleException("This user was changed by someone else. Reload and retry.");
        }
        boolean active = request.active() == null ? membership.isActive() : request.active();
        guardOwnership(ctx, membership, request.role(), active);
        Set<Long> branchIds = validatedBranches(ctx.companyId(), request.role(), request.branchIds());

        membership.getUser().setFullName(request.fullName().trim());
        membership.setPermissionSet(permissionSetOf(request.role()));
        membership.setActive(active);
        membership.assignBranches(branchIds);
        return toView(memberships.saveAndFlush(membership));
    }

    /** The membership of a team member of this company; people without a portal role are not team members. */
    private CompanyUser teamMember(Long companyId, Long userId) {
        return memberships.findByUserIdAndCompanyId(userId, companyId)
                .filter(m -> m.portalRole().isPresent())
                .orElseThrow(() -> new NotFoundException("User", userId));
    }

    private PermissionSet permissionSetOf(Role role) {
        return permissionSets.findByCode(role.permissionSetCode())
                .orElseThrow(() -> new IllegalStateException(
                        "Permission set " + role.permissionSetCode() + " is missing; run the database migrations"));
    }

    /** Never lock the enterprise out: keep one active owner, and nobody may deactivate or demote themselves. */
    private void guardOwnership(CompanyContext ctx, CompanyUser membership, Role newRole, boolean newActive) {
        boolean wasOwner = membership.portalRole().filter(r -> r == Role.OWNER).isPresent();
        boolean losesOwnerAccess = wasOwner && membership.isActive() && (newRole != Role.OWNER || !newActive);
        if (!losesOwnerAccess) {
            return;
        }
        if (membership.getUser().getId().equals(ctx.userId())) {
            throw new BusinessRuleException("You cannot remove your own owner access");
        }
        if (memberships.countByCompanyIdAndPermissionSetCodeAndStatus(ctx.companyId(),
                Role.OWNER.permissionSetCode(), CompanyUserStatus.ACTIVE) <= 1) {
            throw new BusinessRuleException("The enterprise must keep at least one active owner");
        }
    }

    /** Owners work everywhere (no assignments stored); managers and staff need 1+ branches of this company. */
    private Set<Long> validatedBranches(Long companyId, Role role, Set<Long> requested) {
        if (role == Role.OWNER) {
            return new HashSet<>();
        }
        Set<Long> ids = requested == null ? Set.of() : requested;
        if (ids.isEmpty()) {
            throw new BusinessRuleException("Assign at least one branch to a " + role.name().toLowerCase());
        }
        if (branchLookup.findAll(companyId, ids).size() != ids.size()) {
            throw new BusinessRuleException("One or more branches do not belong to this enterprise");
        }
        return new HashSet<>(ids);
    }

    private static UserView toView(CompanyUser m) {
        return new UserView(m.getUser().getId(), m.getUser().getEmail(), m.getUser().getFullName(),
                m.portalRole().orElseThrow(), m.isActive(), m.getBranchIds().stream().sorted().toList(),
                m.getCreatedAt(), m.revision());
    }
}

