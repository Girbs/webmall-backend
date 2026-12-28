package com.webmall.sales.service;

import com.webmall.branch.api.BranchLookup;
import com.webmall.company.api.CompanyLookup;
import com.webmall.company.domain.CompanyStatus;
import com.webmall.sales.api.OrderDtos.CheckoutRequest;
import com.webmall.sales.api.OrderDtos.OrderView;
import com.webmall.sales.api.OrderDtos.Quote;
import com.webmall.sales.api.OrderDtos.QuoteRequest;
import com.webmall.sales.api.PaymentDtos.RecordPaymentRequest;
import com.webmall.sales.api.ShipmentDtos.ShipRequest;
import com.webmall.sales.domain.SalesOrder;
import com.webmall.sales.repository.SalesOrderRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.Permission;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** In-person handover and payment recording commit together. No external payment is initiated here. */
@Service
@RequiredArgsConstructor
public class CheckoutService {
    private final com.webmall.identity.service.Acquisition acquisition;
    private final com.webmall.rewards.Rewards rewards;
    private final AccessPolicy access;
    private final CompanyLookup companies;
    private final BranchLookup branches;
    private final OrderAssembly assembly;
    private final SalesOrderRepository orders;
    private final OrderService views;
    private final ShipmentService shipments;
    private final PaymentService payments;

    private Long authorize(Long branch) {
        Long companyId = access.requireBranchPermission(Permission.ORDER_MANAGE, branch).companyId();
        access.requireBranchPermission(Permission.ORDER_VIEW, branch);
        access.requireBranchPermission(Permission.SHIPMENT_MANAGE, branch);
        access.requireBranchPermission(Permission.PAYMENT_MANAGE, branch);
        access.requireBranchPermission(Permission.INVENTORY_VIEW, branch);
        access.requireBranchPermission(Permission.PRODUCT_VIEW, branch);
        if (!companies.licensed(companyId, "POS") || !companies.licensed(companyId,"COMMERCE")) throw new BusinessRuleException("Point of sale is not enabled");
        return companyId;
    }

    public com.webmall.identity.service.Acquisition.Match lookup(Long branch,String contact) {
        authorize(branch);
        return acquisition.lookup(contact,access.requireBranchPermission(Permission.ORDER_MANAGE,branch));
    }

    public void resend(long branch, String email) {
        authorize(branch);
        acquisition.resend(branch,email,access.requireBranchPermission(Permission.ORDER_MANAGE,branch));
    }

    public java.util.List<com.webmall.identity.service.Acquisition.AcquisitionRow> performance() {
        return acquisition.performance(com.webmall.shared.security.CompanyContextHolder.require());
    }

    private SalesOrder prepare(Long companyId, QuoteRequest request) {
        Long branch = request.branchId();
        var company = companies.getView(companyId);
        if (!company.sellsInStore() || company.status() != CompanyStatus.ACTIVE
                || !branches.activeBranchIds(companyId, List.of(branch)).contains(branch)) {
            throw new BusinessRuleException("In-store sales require an active sales branch and company");
        }
        return assembly.prepare(company, List.of(branch), request.lines(), null, null, null, null);
    }

    private java.util.Map<String,java.math.BigDecimal> discounts(SalesOrder order,List<String> codes) {
        if(codes==null || codes.isEmpty()) return java.util.Map.of();
        var applied=rewards.price(-1L,codes,order.getCurrency(),order.getTotal(),"IN_STORE");
        applied.values().forEach(amount->order.setTotal(order.getTotal().subtract(amount)));
        if(order.getTotal().compareTo(new java.math.BigDecimal("0.01"))<0)
            throw new BusinessRuleException("This register requires a positive payment. Remove a coupon.");
        return applied;
    }

    @Transactional
    public Quote quote(QuoteRequest request) {
        var order = prepare(authorize(request.branchId()), request);
        var applied=discounts(order,request.codes());
        return new Quote(order.getCurrency(), order.getSubtotal(), order.getTaxTotal(), order.getTotal(),
                order.isPricesIncludeTax(),applied);
    }

    @Transactional
    public OrderView checkout(CheckoutRequest request) {
        Long branch = request.branchId();
        Long companyId = authorize(branch);
        String key = request.key().trim();
        var previous = orders.findByCompanyIdAndBranchIdAndCheckoutKey(companyId, branch, key);
        if (previous.isPresent()) return views.get(previous.get().getId());
        var order = prepare(companyId, new QuoteRequest(branch, request.lines()));
        var applied=discounts(order,request.codes());
        if (!order.getCurrency().equals(request.currency()) || order.getTotal().compareTo(request.amount()) != 0) {
            throw new BusinessRuleException("Payment must match the full order total including tax. Check prices and currency.");
        }
        assembly.assignReference(order);
        order.setCheckoutKey(key);
        var ctx=access.requireBranchPermission(Permission.ORDER_MANAGE,branch);
        order.setAgentId(ctx.userId());
        order.setCustomerId(acquisition.counter(request.buyer(),ctx,branch));
        Long id = orders.saveAndFlush(order).getId();
        applied.forEach((code,amount)->rewards.redeem(code,id,amount));
        payments.record(id, new RecordPaymentRequest(request.method(), order.getTotal(), null, key));
        var shipment = shipments.ship(id, new ShipRequest(key, null, null, "In-store handover", null));
        shipments.deliver(shipment.shipment().id());
        return views.get(id);
    }
}
