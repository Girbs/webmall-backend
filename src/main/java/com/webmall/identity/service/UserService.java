package com.webmall.identity.service;

import com.webmall.branch.api.BranchLookup;
import com.webmall.identity.api.UserRequest;
import com.webmall.identity.api.UserRequest.Assignment;
import com.webmall.identity.api.UserView;
import com.webmall.identity.domain.CompanyUser;
import com.webmall.identity.domain.PermissionSet;
import com.webmall.identity.domain.Role;
import com.webmall.identity.domain.User;
import com.webmall.identity.repository.CompanyUserRepository;
import com.webmall.identity.repository.RoleRepository;
import com.webmall.identity.repository.UserRepository;
import com.webmall.identity.security.CompanyContexts;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.ForbiddenException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The people of the signed-in company. An employee is a {@link User} (the person) plus a {@link CompanyUser} (the
 * membership) whose authority is the role held at each assigned branch. The API id of an employee is the person's id.
 * Nobody can grant more than they hold: a role may only be assigned where the grantor has USER_MANAGE and already
 * holds every permission the role carries.
 */
@Service
public class UserService {

    private final UserRepository users;
    private final CompanyUserRepository memberships;
    private final RoleRepository roles;
    private final BranchLookup branchLookup;
    private final AccessPolicy accessPolicy;

    public UserService(UserRepository users, CompanyUserRepository memberships, RoleRepository roles,
                       BranchLookup branchLookup, AccessPolicy accessPolicy) {
        this.users = users;
        this.memberships = memberships;
        this.roles = roles;
        this.branchLookup = branchLookup;
        this.accessPolicy = accessPolicy;
    }

    /** Owners see everyone; employees only people who work in at least one of their own branches. */
    @Transactional(readOnly = true)
    public List<UserView> list() {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.USER_VIEW);
        return memberships.findByCompanyIdOrderByUserFirstNameAscUserLastNameAsc(ctx.companyId()).stream()
                .filter(UserService::isTeamMember)
                .filter(m -> ctx.isOwner() || sharesBranch(ctx, m))
                .map(UserService::toView).toList();
    }

    @Transactional
    public UserView create(UserRequest request) {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.USER_MANAGE);
        String email = request.email().trim().toLowerCase();
        // An e-mail identifies one global person. Attaching an existing person to another company needs an invitation
        // flow with the person's consent (real authentication); until then it is refused, which also keeps one
        // company from reading or editing another company's people.
        if (users.existsByEmailIgnoreCase(email)) {
            throw new BusinessRuleException("The email " + email + " is already registered");
        }
        Map<Long, Role> wanted = validatedAssignments(ctx, request.assignments());
        if (wanted.isEmpty()) {
            throw new BusinessRuleException("Assign at least one branch and role to the employee");
        }
        requireManageableChanges(ctx, Map.of(), wanted);

        CompanyUser membership = new CompanyUser();
        membership.setUser(users.save(newPerson(email, request)));
        membership.setCompanyId(ctx.companyId());
        membership.setStatus(request.status() == null ? RecordStatus.ACTIVE : request.status());
        membership.assignBranches(wanted);
        return toView(memberships.save(membership));
    }

    @Transactional
    public UserView update(Long id, UserRequest request) {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.USER_MANAGE);
        CompanyUser membership = memberships.findByUserIdAndCompanyId(id, ctx.companyId())
                .filter(UserService::isTeamMember)
                .filter(m -> ctx.isOwner() || sharesBranch(ctx, m))
                .orElseThrow(() -> new NotFoundException("User", id));
        if (request.version() == null || !request.version().equals(membership.revision())) {
            throw new BusinessRuleException("This user was changed by someone else. Reload and retry.");
        }
        RecordStatus status = request.status() == null ? membership.getStatus() : request.status();
        guardOwnership(ctx, membership, status);

        Map<Long, Role> current = new HashMap<>();
        membership.getBranches().forEach(b -> current.put(b.getBranchId(), b.getRole()));
        Map<Long, Role> wanted = validatedAssignments(ctx, request.assignments());
        if (wanted.isEmpty() && !membership.isOwner()) {
            throw new BusinessRuleException("Assign at least one branch and role to the employee");
        }
        requireManageableChanges(ctx, current, wanted);

        // the person is global: only touch their details when this company is the only one they belong to
        if (memberships.countByUserId(membership.getUser().getId()) == 1) {
            membership.getUser().setFullName(request.fullName());
            membership.getUser().setPhone(blankToNull(request.phone()));
        }
        membership.setStatus(status);
        membership.assignBranches(wanted);
        return toView(memberships.saveAndFlush(membership));
    }

    private static User newPerson(String email, UserRequest request) {
        User person = new User();
        person.setEmail(email);
        person.setFullName(request.fullName());
        person.setPhone(blankToNull(request.phone()));
        return person;
    }

    /** Branch id to role; every branch active and of this company, every role active and of this company. */
    private Map<Long, Role> validatedAssignments(CompanyContext ctx, List<Assignment> requested) {
        Map<Long, Role> wanted = new HashMap<>();
        for (Assignment a : requested == null ? List.<Assignment>of() : requested) {
            Role role = roles.findByIdAndCompanyId(a.roleId(), ctx.companyId())
                    .filter(r -> r.getStatus() == RecordStatus.ACTIVE)
                    .orElseThrow(() -> new BusinessRuleException("Role " + a.roleId() + " is not available in this company"));
            if (wanted.put(a.branchId(), role) != null) {
                throw new BusinessRuleException("Branch " + a.branchId() + " is assigned twice");
            }
        }
        Set<Long> active = branchLookup.activeBranchIds(ctx.companyId(), wanted.keySet());
        if (!active.containsAll(wanted.keySet())) {
            throw new BusinessRuleException("One or more branches do not exist, are inactive or belong to another company");
        }
        return wanted;
    }

    /** Every added, removed or re-roled branch needs USER_MANAGE there, and a new role may not exceed the grantor. */
    private static void requireManageableChanges(CompanyContext ctx, Map<Long, Role> current, Map<Long, Role> wanted) {
        Set<Long> touched = new HashSet<>(current.keySet());
        touched.addAll(wanted.keySet());
        for (Long branchId : touched) {
            Role before = current.get(branchId);
            Role after = wanted.get(branchId);
            if (before != null && after != null && before.getId().equals(after.getId())) {
                continue;
            }
            if (!ctx.can(Permission.USER_MANAGE, branchId)) {
                throw new ForbiddenException("You may not change employees in branch " + branchId);
            }
            if (after != null && !ctx.isOwner() && !heldAt(ctx, branchId).containsAll(permissionsOf(after))) {
                throw new ForbiddenException(
                        "Role '" + after.getName() + "' grants more than you hold in branch " + branchId);
            }
        }
    }

    private static Set<Permission> heldAt(CompanyContext ctx, Long branchId) {
        var access = ctx.branches().get(branchId);
        return access == null ? Set.of() : access.permissions();
    }

    private static Set<Permission> permissionsOf(Role role) {
        return CompanyContexts.permissionsOf(role.getPermissionSets());
    }

    /** Never lock the company out: keep one active owner, and nobody may deactivate themselves. */
    private void guardOwnership(CompanyContext ctx, CompanyUser membership, RecordStatus newStatus) {
        boolean deactivating = membership.isActive() && newStatus != RecordStatus.ACTIVE;
        if (!deactivating) {
            return;
        }
        if (membership.getUser().getId().equals(ctx.userId())) {
            throw new BusinessRuleException("You cannot deactivate yourself");
        }
        if (membership.isOwner() && memberships.countByCompanyIdAndPermissionSetAudienceAndStatus(ctx.companyId(),
                PermissionSet.Audience.COMPANY_OWNER, RecordStatus.ACTIVE) <= 1) {
            throw new BusinessRuleException("The company must keep at least one active owner");
        }
    }

    private static boolean sharesBranch(CompanyContext ctx, CompanyUser membership) {
        return membership.getBranches().stream().anyMatch(b -> ctx.branchIds().contains(b.getBranchId()));
    }

    /** Owners and employees with at least one branch assignment; a customer membership is not a team member. */
    private static boolean isTeamMember(CompanyUser membership) {
        return membership.isOwner() || !membership.getBranches().isEmpty();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static UserView toView(CompanyUser m) {
        List<UserView.Assignment> assignments = m.getBranches().stream()
                .map(b -> new UserView.Assignment(b.getBranchId(), b.getRole().getId(), b.getRole().getName(),
                        b.getStatus()))
                .sorted(Comparator.comparing(UserView.Assignment::branchId)).toList();
        return new UserView(m.getUser().getId(), m.getUser().getEmail(), m.getUser().getFullName(),
                m.getUser().getPhone(), m.isOwner(), m.getStatus(), assignments, m.getCreatedAt(), m.revision());
    }
}

