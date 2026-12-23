package com.webmall.identity.service;

import com.webmall.identity.api.AuthorizationDtos.PermissionSetRequest;
import com.webmall.identity.api.AuthorizationDtos.PermissionSetView;
import com.webmall.identity.api.AuthorizationDtos.PermissionView;
import com.webmall.identity.domain.PermissionDefinition;
import com.webmall.identity.domain.PermissionSet;
import com.webmall.identity.repository.PermissionRepository;
import com.webmall.identity.repository.PermissionSetRepository;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.ForbiddenException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Custom permission sets of the signed-in company. Global (standard) sets are read-only here: they are managed by
 * Webmall through migrations. A custom set can only bundle existing permissions the author already holds, so a
 * company administrator can never mint authority beyond their own.
 */
@Service
public class PermissionSetService {

    private final PermissionSetRepository sets;
    private final PermissionRepository permissions;
    private final AccessPolicy accessPolicy;

    public PermissionSetService(PermissionSetRepository sets, PermissionRepository permissions,
                                AccessPolicy accessPolicy) {
        this.sets = sets;
        this.permissions = permissions;
        this.accessPolicy = accessPolicy;
    }

    /** The permission catalogue, so the portal can offer the combinations that exist. */
    @Transactional(readOnly = true)
    public List<PermissionView> catalogue() {
        accessPolicy.requireCompanyPermission(Permission.PERMISSION_SET_MANAGE);
        return permissions.findAllByOrderByModuleAscLabelAsc().stream()
                .filter(p -> p.getStatus() == RecordStatus.ACTIVE && p.getType() == PermissionDefinition.Type.MERCHANT)
                .map(p -> new PermissionView(p.getDeveloperName(), p.getLabel(), p.getDescription(), p.getModule(),
                        p.getType().name()))
                .toList();
    }

    /** Merchant-facing global sets plus the company's own; customer and owner sets are never offered. */
    @Transactional(readOnly = true)
    public List<PermissionSetView> list() {
        CompanyContext ctx = accessPolicy.requireCompanyPermission(Permission.PERMISSION_SET_MANAGE);
        return sets.findByCompanyIdIsNullOrCompanyIdOrderByCustomAscLabelAsc(ctx.companyId()).stream()
                .filter(s -> s.getAudience() == PermissionSet.Audience.MERCHANT)
                .map(PermissionSetService::toView).toList();
    }

    @Transactional
    public PermissionSetView create(PermissionSetRequest request) {
        CompanyContext ctx = accessPolicy.requireCompanyPermission(Permission.PERMISSION_SET_MANAGE);
        String name = request.name().trim().toUpperCase().replace(' ', '_');
        if (sets.existsByCompanyIdAndNameIgnoreCase(ctx.companyId(), name)) {
            throw new BusinessRuleException("A permission set named '" + name + "' already exists");
        }
        PermissionSet set = new PermissionSet();
        set.setCompanyId(ctx.companyId());
        set.setCustom(true);
        set.setName(name);
        apply(set, request, ctx);
        return toView(sets.save(set));
    }

    @Transactional
    public PermissionSetView update(Long id, PermissionSetRequest request) {
        CompanyContext ctx = accessPolicy.requireCompanyPermission(Permission.PERMISSION_SET_MANAGE);
        PermissionSet set = customSet(ctx, id);
        if (request.version() == null || !request.version().equals(set.getVersion())) {
            throw new BusinessRuleException("This permission set was changed by someone else. Reload and retry.");
        }
        apply(set, request, ctx);
        return toView(sets.saveAndFlush(set));
    }

    private void apply(PermissionSet set, PermissionSetRequest request, CompanyContext ctx) {
        Set<String> names = request.permissions() == null ? Set.of() : request.permissions();
        List<PermissionDefinition> found = permissions.findByDeveloperNameIn(names);
        if (found.size() != names.size()) {
            throw new BusinessRuleException("Unknown permission in the request");
        }
        Set<String> held = ctx.permissions().stream().map(Enum::name).collect(Collectors.toSet());
        for (PermissionDefinition p : found) {
            if (p.getStatus() != RecordStatus.ACTIVE || p.getType() != PermissionDefinition.Type.MERCHANT) {
                throw new BusinessRuleException("Permission " + p.getDeveloperName() + " cannot be used in a merchant set");
            }
            if (!held.contains(p.getDeveloperName())) {
                throw new ForbiddenException("You cannot grant a permission you do not hold: " + p.getDeveloperName());
            }
        }
        set.setLabel(request.label().trim());
        set.setDescription(request.description() == null || request.description().isBlank()
                ? null : request.description().trim());
        set.setStatus(request.status() == null ? RecordStatus.ACTIVE : request.status());
        set.setPermissions(new HashSet<>(found));
    }

    /** Standard sets and other companies' sets are indistinguishable from "not found". */
    private PermissionSet customSet(CompanyContext ctx, Long id) {
        return sets.findByIdAndCompanyId(id, ctx.companyId()).filter(PermissionSet::isCustom)
                .orElseThrow(() -> new NotFoundException("Permission set", id));
    }

    static PermissionSetView toView(PermissionSet s) {
        Set<String> names = s.getPermissions().stream().map(PermissionDefinition::getDeveloperName)
                .collect(Collectors.toCollection(TreeSet::new));
        return new PermissionSetView(s.getId(), s.getName(), s.getLabel(), s.getDescription(), s.isCustom(),
                s.getAudience().name(), s.getStatus(), names, s.getUpdatedAt(), s.getVersion());
    }
}

