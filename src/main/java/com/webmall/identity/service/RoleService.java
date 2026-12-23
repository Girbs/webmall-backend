package com.webmall.identity.service;

import com.webmall.identity.api.AuthorizationDtos.RoleRequest;
import com.webmall.identity.api.AuthorizationDtos.RoleView;
import com.webmall.identity.domain.PermissionSet;
import com.webmall.identity.domain.Role;
import com.webmall.identity.repository.PermissionSetRepository;
import com.webmall.identity.repository.RoleRepository;
import com.webmall.identity.security.CompanyContexts;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.ForbiddenException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextHolder;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Company roles: functional collections of permission sets, assigned to employees per branch. A role can only bundle
 * merchant-audience sets that are global or belong to this company, and only permissions the author already holds.
 */
@Service
public class RoleService {

    private final RoleRepository roles;
    private final PermissionSetRepository sets;
    private final AccessPolicy accessPolicy;

    public RoleService(RoleRepository roles, PermissionSetRepository sets, AccessPolicy accessPolicy) {
        this.roles = roles;
        this.sets = sets;
        this.accessPolicy = accessPolicy;
    }

    /** Roles are listed to anyone who can manage roles or assign them to employees. */
    @Transactional(readOnly = true)
    public List<RoleView> list() {
        CompanyContext ctx = CompanyContextHolder.require();
        if (!ctx.can(Permission.ROLE_MANAGE) && !ctx.can(Permission.USER_MANAGE)) {
            throw new ForbiddenException("You do not have the permission: " + Permission.ROLE_MANAGE);
        }
        return roles.findByCompanyIdOrderByNameAsc(ctx.companyId()).stream().map(RoleService::toView).toList();
    }

    @Transactional
    public RoleView create(RoleRequest request) {
        CompanyContext ctx = accessPolicy.requireCompanyPermission(Permission.ROLE_MANAGE);
        String name = request.name().trim();
        if (roles.existsByCompanyIdAndNameIgnoreCase(ctx.companyId(), name)) {
            throw new BusinessRuleException("A role named '" + name + "' already exists");
        }
        Role role = new Role();
        role.setCompanyId(ctx.companyId());
        role.setName(name);
        apply(role, request, ctx);
        return toView(roles.save(role));
    }

    @Transactional
    public RoleView update(Long id, RoleRequest request) {
        CompanyContext ctx = accessPolicy.requireCompanyPermission(Permission.ROLE_MANAGE);
        Role role = roles.findByIdAndCompanyId(id, ctx.companyId()).orElseThrow(() -> new NotFoundException("Role", id));
        if (request.version() == null || !request.version().equals(role.getVersion())) {
            throw new BusinessRuleException("This role was changed by someone else. Reload and retry.");
        }
        String name = request.name().trim();
        if (roles.existsByCompanyIdAndNameIgnoreCaseAndIdNot(ctx.companyId(), name, id)) {
            throw new BusinessRuleException("A role named '" + name + "' already exists");
        }
        if (request.status() == RecordStatus.INACTIVE && roles.countActiveAssignments(id) > 0) {
            throw new BusinessRuleException("Reassign the employees holding this role before deactivating it");
        }
        role.setName(name);
        apply(role, request, ctx);
        return toView(roles.saveAndFlush(role));
    }

    private void apply(Role role, RoleRequest request, CompanyContext ctx) {
        Set<Long> ids = request.permissionSetIds() == null ? Set.of() : request.permissionSetIds();
        Set<PermissionSet> chosen = new HashSet<>();
        for (Long setId : ids) {
            PermissionSet set = sets.findById(setId)
                    .filter(s -> s.getCompanyId() == null || s.getCompanyId().equals(ctx.companyId()))
                    .filter(s -> s.getAudience() == PermissionSet.Audience.MERCHANT && s.getStatus() == RecordStatus.ACTIVE)
                    .orElseThrow(() -> new BusinessRuleException("Permission set " + setId + " cannot be used in a role"));
            chosen.add(set);
        }
        if (!ctx.permissions().containsAll(CompanyContexts.permissionsOf(chosen))) {
            throw new ForbiddenException("You cannot grant permissions you do not hold");
        }
        role.setDescription(request.description() == null || request.description().isBlank()
                ? null : request.description().trim());
        role.setStatus(request.status() == null ? RecordStatus.ACTIVE : request.status());
        role.setPermissionSets(chosen);
    }

    static RoleView toView(Role r) {
        Set<Long> setIds = r.getPermissionSets().stream().map(PermissionSet::getId).collect(Collectors.toSet());
        return new RoleView(r.getId(), r.getName(), r.getDescription(), r.getStatus(), setIds, r.getUpdatedAt(),
                r.getVersion());
    }
}
