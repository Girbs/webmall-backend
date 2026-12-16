package com.webmall.receiving.service;

import com.webmall.catalog.api.VariantPricing;
import com.webmall.catalog.api.VariantRef;
import com.webmall.location.api.LocationView;
import com.webmall.merchant.api.MerchantView;
import com.webmall.receiving.api.Financials;
import com.webmall.receiving.api.ReceptionRequest;
import com.webmall.receiving.api.ReceptionView;
import com.webmall.receiving.domain.AllocationMethod;
import com.webmall.receiving.domain.Reception;
import com.webmall.receiving.domain.ReceptionDocument;
import com.webmall.receiving.domain.ReceptionEvent;
import com.webmall.receiving.domain.ReceptionExpense;
import com.webmall.receiving.domain.ReceptionLine;
import com.webmall.receiving.domain.ReceptionStatus;
import com.webmall.receiving.repository.ReceptionEventRepository;
import com.webmall.receiving.repository.ReceptionRepository;
import com.webmall.receiving.repository.SupplierRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.finance.Money;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import com.webmall.shared.sequence.DocumentNumbers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Creating and editing receptions (the paperwork). Nothing here touches stock quantities: that only happens when a
 * delivery is confirmed (see {@link ReceptionPostingService}). A reception can be edited until its first delivery.
 */
@Service
public class ReceptionService {

    static final String PREFIX = "RCV";

    private final ReceptionRepository receptions;
    private final ReceptionEventRepository events;
    private final SupplierRepository suppliers;
    private final ReceptionViews views;
    private final ReceivingSupport support;
    private final DocumentNumbers numbers;
    private final AccessPolicy accessPolicy;

    public ReceptionService(ReceptionRepository receptions, ReceptionEventRepository events,
                            SupplierRepository suppliers, ReceptionViews views, ReceivingSupport support,
                            DocumentNumbers numbers, AccessPolicy accessPolicy) {
        this.receptions = receptions;
        this.events = events;
        this.suppliers = suppliers;
        this.views = views;
        this.support = support;
        this.numbers = numbers;
        this.accessPolicy = accessPolicy;
    }

    /** The figures of a reception as entered in the form, without saving anything. */
    @Transactional(readOnly = true)
    public Financials preview(ReceptionRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.RECEPTION_MANAGE);
        accessPolicy.requirePermission(Permission.INVENTORY_COST_VIEW);
        MerchantView merchant = support.merchant(ctx.merchantId());
        Reception draft = new Reception(ctx.merchantId(), "PREVIEW", support.writable(ctx, request.locationId()).id());
        draft.setCurrency(merchant.currency());
        draft.setPricesIncludeTax(merchant.pricesIncludeTax());
        fill(ctx, merchant, draft, request);
        return ReceptionViews.financials(draft);
    }

    @Transactional
    public ReceptionView create(ReceptionRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.RECEPTION_MANAGE);
        LocationView location = support.writable(ctx, request.locationId());
        MerchantView merchant = support.merchant(ctx.merchantId());
        Reception reception = new Reception(ctx.merchantId(), numbers.next(ctx.merchantId(), PREFIX), location.id());
        reception.setCurrency(merchant.currency());
        reception.setPricesIncludeTax(merchant.pricesIncludeTax());
        fill(ctx, merchant, reception, request);
        reception.setStatus(request.submit() ? ReceptionStatus.PENDING : ReceptionStatus.DRAFT);
        Reception saved = receptions.saveAndFlush(reception);
        record(ctx, saved, "CREATED", request.submit()
                ? "Created and confirmed with the supplier: goods expected" : "Saved as a draft");
        return views.view(ctx, saved);
    }

    @Transactional
    public ReceptionView update(Long id, ReceptionRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.RECEPTION_MANAGE);
        Reception reception = receptions.findForUpdate(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("Reception", id));
        requireEditable(ctx, reception);
        if (request.version() != null && !request.version().equals(reception.getVersion())) {
            throw new BusinessRuleException("This reception was changed by someone else. Reload it and try again.");
        }
        reception.setLocationId(support.writable(ctx, request.locationId()).id());
        fill(ctx, support.merchant(ctx.merchantId()), reception, request);
        if (request.submit() && reception.getStatus() == ReceptionStatus.DRAFT) {
            reception.setStatus(ReceptionStatus.PENDING);
        }
        Reception saved = receptions.saveAndFlush(reception);
        record(ctx, saved, "UPDATED", saved.getStatus() == ReceptionStatus.PENDING && request.submit()
                ? "Edited and confirmed with the supplier" : "Edited");
        return views.view(ctx, saved);
    }

    /** DRAFT to PENDING: the goods are now expected, and can be received. */
    @Transactional
    public ReceptionView submit(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.RECEPTION_MANAGE);
        Reception reception = receptions.findForUpdate(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("Reception", id));
        if (reception.getStatus() != ReceptionStatus.DRAFT) {
            throw new BusinessRuleException("Only a draft can be confirmed; " + reception.getReference() + " is "
                    + reception.getStatus().name().toLowerCase().replace('_', ' '));
        }
        reception.setStatus(ReceptionStatus.PENDING);
        Reception saved = receptions.saveAndFlush(reception);
        record(ctx, saved, "SUBMITTED", "Confirmed with the supplier: goods expected");
        return views.view(ctx, saved);
    }

    /** Calls the reception off. Only possible before any goods were posted; afterwards use "close short". */
    @Transactional
    public ReceptionView cancel(Long id, String reason) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.RECEPTION_MANAGE);
        Reception reception = receptions.findForUpdate(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("Reception", id));
        support.writable(ctx, reception.getLocationId());
        if (reception.hasPostings()) {
            throw new BusinessRuleException("Goods of " + reception.getReference() + " were already received; "
                    + "close the rest instead of cancelling");
        }
        if (reception.getStatus() == ReceptionStatus.CANCELLED) {
            throw new BusinessRuleException(reception.getReference() + " is already cancelled");
        }
        reception.setStatus(ReceptionStatus.CANCELLED);
        reception.setCancelledAt(Instant.now());
        reception.setCancelledBy(ctx.email());
        reception.setCancelReason(ReceivingSupport.clean(reason));
        Reception saved = receptions.saveAndFlush(reception);
        record(ctx, saved, "CANCELLED", "Cancelled: " + saved.getCancelReason());
        return views.view(ctx, saved);
    }

    @Transactional(readOnly = true)
    public ReceptionView get(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_VIEW);
        Reception reception = receptions.findByIdAndMerchantId(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("Reception", id));
        boolean hiddenDraft = reception.getStatus() == ReceptionStatus.DRAFT && !ctx.can(Permission.RECEPTION_MANAGE);
        if (!ctx.canAccessLocation(reception.getLocationId()) || hiddenDraft) {
            throw new NotFoundException("Reception", id);
        }
        return views.view(ctx, reception);
    }

    /** Receptions at the caller's locations, newest first. Drafts are only visible to people who manage receptions. */
    @Transactional(readOnly = true)
    public com.webmall.shared.api.PageView<com.webmall.receiving.api.ReceptionSummary> list(
            Long locationId, ReceptionStatus status, Long supplierId, String search, boolean openOnly, int page,
            int size) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_VIEW);
        Map<Long, LocationView> places = support.readable(ctx, locationId);
        int safeSize = Math.min(Math.max(size, 1), 100);
        if (places.isEmpty()) {
            return new com.webmall.shared.api.PageView<>(List.of(), 0, safeSize, 0, 0);
        }
        String pattern = "%" + (search == null ? "" : search.trim().toLowerCase(java.util.Locale.ROOT)) + "%";
        org.springframework.data.domain.Page<Reception> found = receptions.search(ctx.merchantId(), places.keySet(),
                locationId, status, supplierId, pattern, ctx.can(Permission.RECEPTION_MANAGE), openOnly,
                org.springframework.data.domain.PageRequest.of(Math.max(page, 0), safeSize));
        return new com.webmall.shared.api.PageView<>(views.summaries(ctx, found.getContent()), found.getNumber(),
                found.getSize(), found.getTotalElements(), found.getTotalPages());
    }

    /**
     * Copies the form into the reception: rates, lines, expenses and documents. Quantities must be whole and positive,
     * prices are never negative, and a variant may appear once. Unknown or archived variants and suppliers of another
     * merchant are refused. Missing prices default to the catalog's declared cost (purchase) and price (selling).
     */
    private void fill(MerchantContext ctx, MerchantView merchant, Reception r, ReceptionRequest request) {
        if (request.supplierId() != null && suppliers.findByIdAndMerchantId(request.supplierId(), ctx.merchantId())
                .isEmpty()) {
            throw new NotFoundException("Supplier", request.supplierId());
        }
        r.setSupplierId(request.supplierId());
        r.setPurchaseOrderRef(ReceivingSupport.clean(request.purchaseOrderRef()));
        r.setReceptionDate(request.receptionDate() == null ? support.today(merchant) : request.receptionDate());
        r.setCommissionRate(request.commissionRate() == null ? BigDecimal.ZERO : request.commissionRate());
        r.setPaymentFeeRate(request.paymentFeeRate() == null ? BigDecimal.ZERO : request.paymentFeeRate());
        r.setNotes(ReceivingSupport.clean(request.notes()));

        Set<Long> seen = new HashSet<>();
        for (ReceptionRequest.Line line : request.lines()) {
            if (!seen.add(line.variantId())) {
                throw new BusinessRuleException("The same item is on this reception twice; merge the quantities");
            }
        }
        Map<Long, VariantRef> refs = support.receivableVariants(ctx.merchantId(), seen);
        Map<Long, VariantPricing> prices = support.pricing(ctx.merchantId(), seen);
        r.getLines().clear();
        int position = 0;
        for (ReceptionRequest.Line input : request.lines()) {
            VariantRef ref = refs.get(input.variantId());
            VariantPricing price = prices.get(input.variantId());
            ReceptionLine line = new ReceptionLine(ctx.merchantId(), ref.variantId(), ref.sku(), ref.productName());
            line.setPosition(position++);
            line.setUnitOfMeasure(ref.unitOfMeasure());
            line.setExpectedQuantity(input.expectedQuantity());
            line.setUnitPrice(Money.round(input.unitPrice()));
            line.setListPrice(input.listPrice() != null ? Money.round(input.listPrice())
                    : price == null || price.price() == null ? null : Money.round(price.price()));
            line.setTaxRate(input.taxRate() != null ? input.taxRate()
                    : merchant.defaultTaxRate() == null ? BigDecimal.ZERO : merchant.defaultTaxRate());
            r.addLine(line);
        }
        r.getExpenses().clear();
        position = 0;
        for (ReceptionRequest.Expense input : request.expenses() == null
                ? List.<ReceptionRequest.Expense>of() : request.expenses()) {
            ReceptionExpense expense = new ReceptionExpense(ctx.merchantId(), input.category(),
                    ReceivingSupport.clean(input.description()), Money.round(input.amount()),
                    input.allocationMethod() == null ? AllocationMethod.VALUE : input.allocationMethod());
            expense.setPosition(position++);
            r.addExpense(expense);
        }
        r.getDocuments().clear();
        for (ReceptionRequest.Document input : request.documents() == null
                ? List.<ReceptionRequest.Document>of() : request.documents()) {
            r.addDocument(new ReceptionDocument(ctx.merchantId(), input.label().trim(), input.url().trim(),
                    ctx.email()));
        }
    }

    private void requireEditable(MerchantContext ctx, Reception reception) {
        support.writable(ctx, reception.getLocationId());
        if (reception.hasPostings()) {
            throw new BusinessRuleException(reception.getReference() + " already has received goods, so its prices "
                    + "and quantities can no longer be edited");
        }
        if (reception.getStatus() != ReceptionStatus.DRAFT && reception.getStatus() != ReceptionStatus.PENDING) {
            throw new BusinessRuleException(reception.getReference() + " is "
                    + reception.getStatus().name().toLowerCase().replace('_', ' ') + " and cannot be edited");
        }
    }

    private void record(MerchantContext ctx, Reception reception, String type, String message) {
        events.save(new ReceptionEvent(ctx.merchantId(), reception.getId(), type, message, ctx.email()));
    }
}
