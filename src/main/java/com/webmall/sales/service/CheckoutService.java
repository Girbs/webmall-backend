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
        return companyId;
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

    @Transactional
    public Quote quote(QuoteRequest request) {
        var order = prepare(authorize(request.branchId()), request);
        return new Quote(order.getCurrency(), order.getSubtotal(), order.getTaxTotal(), order.getTotal(),
                order.isPricesIncludeTax());
    }

    @Transactional
    public OrderView checkout(CheckoutRequest request) {
        Long branch = request.branchId();
        Long companyId = authorize(branch);
        String key = request.key().trim();
        var previous = orders.findByCompanyIdAndBranchIdAndCheckoutKey(companyId, branch, key);
        if (previous.isPresent()) return views.get(previous.get().getId());
        var order = prepare(companyId, new QuoteRequest(branch, request.lines()));
        if (!order.getCurrency().equals(request.currency()) || order.getTotal().compareTo(request.amount()) != 0) {
            throw new BusinessRuleException("Payment must match the full order total including tax. Check prices and currency.");
        }
        assembly.assignReference(order);
        order.setCheckoutKey(key);
        Long id = orders.saveAndFlush(order).getId();
        payments.record(id, new RecordPaymentRequest(request.method(), order.getTotal(), null, key));
        var shipment = shipments.ship(id, new ShipRequest(key, null, null, "In-store handover", null));
        shipments.deliver(shipment.shipment().id());
        return views.get(id);
    }
}
