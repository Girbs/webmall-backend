package com.webmall.shared.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Optional;

/**
 * Establishes the {@link CompanyContext} for every company-scoped API call and clears it afterwards.
 * The context comes only from the configured {@link CompanyContextResolver}, never from request parameters.
 */
@Component
public class CompanyContextInterceptor implements HandlerInterceptor {

    private final ObjectProvider<CompanyContextResolver> resolver;

    private final org.springframework.jdbc.core.JdbcTemplate db;

    public CompanyContextInterceptor(ObjectProvider<CompanyContextResolver> resolver, org.springframework.jdbc.core.JdbcTemplate db) {
        this.db = db;
        this.resolver = resolver;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true; // CORS preflight carries no credentials
        }
        // Resolvers are tried in @Order sequence.
        Optional<CompanyContext> context = resolver.orderedStream()
                .map(r -> r.resolve(request))
                .flatMap(Optional::stream)
                .findFirst();
        var member = context.orElseThrow(UnauthenticatedException::new);
        var features = java.util.Set.copyOf(db.queryForList(
                "select code from company_feature where company_id=?", String.class, member.companyId()));
        CompanyContextHolder.set(licensed(member, features));
        return true;
    }

    private static CompanyContext licensed(CompanyContext member, java.util.Set<String> features) {
        java.util.function.Predicate<Permission> allowed = permission -> switch (permission) {
            case ORDER_VIEW, ORDER_MANAGE -> features.stream().anyMatch(java.util.Set.of("COMMERCE","SERVICES","EVENTS")::contains);
            case PRODUCT_VIEW, PRODUCT_MANAGE -> features.contains("COMMERCE") || features.contains("SERVICES");
            case SUPPLIER_VIEW, SUPPLIER_MANAGE, RECEPTION_VIEW, RECEPTION_MANAGE, INVENTORY_VIEW,
                 TRANSFER_VIEW, TRANSFER_MANAGE, STOCK_COUNT_VIEW, STOCK_COUNT_MANAGE, STOCK_ADJUSTMENT_MANAGE ->
                    features.contains("INVENTORY");
            case SHIPMENT_VIEW, SHIPMENT_MANAGE -> features.contains("DELIVERY");
            case PAYMENT_VIEW, PAYMENT_MANAGE -> features.contains("FINANCE");
            case PROPERTY_VIEW, PROPERTY_MANAGE -> features.contains("REALESTATE");
            default -> true;
        };
        var branches = new java.util.HashMap<Long, CompanyContext.BranchAccess>();
        member.branches().forEach((id, role) -> branches.put(id, new CompanyContext.BranchAccess(id, role.roleName(),
                role.permissions().stream().filter(allowed).collect(java.util.stream.Collectors.toSet()))));
        return new CompanyContext(member.userId(), member.companyId(), member.email(), member.fullName(), member.owner(),
                member.ownerPermissions().stream().filter(allowed).collect(java.util.stream.Collectors.toSet()), branches, features);
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                Exception ex) {
        CompanyContextHolder.clear();
    }
}
