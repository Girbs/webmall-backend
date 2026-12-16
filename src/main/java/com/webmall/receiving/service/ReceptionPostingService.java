package com.webmall.receiving.service;

import com.webmall.catalog.api.VariantRef;
import com.webmall.location.api.LocationView;
import com.webmall.merchant.api.MerchantView;
import com.webmall.receiving.api.ConfirmReceptionRequest;
import com.webmall.receiving.api.ReceptionView;
import com.webmall.receiving.domain.Reception;
import com.webmall.receiving.domain.ReceptionEvent;
import com.webmall.receiving.domain.ReceptionLine;
import com.webmall.receiving.domain.ReceptionPosting;
import com.webmall.receiving.domain.ReceptionPostingLine;
import com.webmall.receiving.domain.ReceptionStatus;
import com.webmall.receiving.repository.ReceptionEventRepository;
import com.webmall.receiving.repository.ReceptionPostingRepository;
import com.webmall.receiving.repository.ReceptionRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import com.webmall.shared.sequence.DocumentNumbers;
import com.webmall.stock.api.GoodsReceiptCommand;
import com.webmall.stock.api.ReceiveStockRequest;
import com.webmall.stock.api.StockGateway;
import com.webmall.stock.api.StockOperationResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Confirming deliveries: the only way a reception changes stock. Every confirmation runs in one transaction under a
 * lock on the reception, so two people (or a double click) cannot post the same goods twice: the same idempotency key
 * returns the first result, a different key can only receive what is still expected, and a failure in stock rolls the
 * whole posting back.
 */
@Service
public class ReceptionPostingService {

    private final ReceptionRepository receptions;
    private final ReceptionPostingRepository postings;
    private final ReceptionEventRepository events;
    private final ReceptionViews views;
    private final ReceivingSupport support;
    private final StockGateway stock;
    private final DocumentNumbers numbers;
    private final AccessPolicy accessPolicy;

    public ReceptionPostingService(ReceptionRepository receptions, ReceptionPostingRepository postings,
                                   ReceptionEventRepository events, ReceptionViews views, ReceivingSupport support,
                                   StockGateway stock, DocumentNumbers numbers, AccessPolicy accessPolicy) {
        this.receptions = receptions;
        this.postings = postings;
        this.events = events;
        this.views = views;
        this.support = support;
        this.stock = stock;
        this.numbers = numbers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional
    public ReceptionView confirm(Long id, ConfirmReceptionRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_ADJUST);
        Reception r = receptions.findForUpdate(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("Reception", id));
        boolean hiddenDraft = r.getStatus() == ReceptionStatus.DRAFT && !ctx.can(Permission.RECEPTION_MANAGE);
        if (!ctx.canAccessLocation(r.getLocationId()) || hiddenDraft) {
            throw new NotFoundException("Reception", id);
        }
        String key = request.idempotencyKey().trim();
        if (postings.findByReceptionIdAndIdempotencyKey(id, key).isPresent()) {
            return views.view(ctx, r); // the same delivery again: nothing is counted twice
        }
        support.writable(ctx, r.getLocationId());
        requireOpen(r);
        post(ctx, r, key, ReceivingSupport.clean(request.note()), counts(r, request), r.getReference());
        return views.view(ctx, r);
    }

    /** Gives up the units that never arrived. Prices stay as they were; the reception becomes RECEIVED. */
    @Transactional
    public ReceptionView closeShort(Long id, String reason) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.RECEPTION_MANAGE);
        Reception r = receptions.findForUpdate(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("Reception", id));
        support.writable(ctx, r.getLocationId());
        if (r.getStatus() != ReceptionStatus.PARTIALLY_RECEIVED) {
            throw new BusinessRuleException(r.getReference() + " can only be closed once part of it was received"
                    + " (status is " + r.getStatus().name().toLowerCase().replace('_', ' ') + ")");
        }
        long missing = r.pendingUnits();
        r.setClosedShort(true);
        r.setStatus(ReceptionStatus.RECEIVED);
        receptions.saveAndFlush(r);
        record(ctx, r, "CLOSED_SHORT", "Closed with " + missing + " unit(s) not delivered: "
                + ReceivingSupport.clean(reason));
        return views.view(ctx, r);
    }

    /**
     * The simple "I received these units" path (and the original POST /stock/receipts). It creates a reception with
     * no prices and confirms it at once, so even a quick receipt has a number, a history and a source on every
     * stock movement. Units enter at the location's current average cost.
     */
    @Transactional
    public StockOperationResult quickReceive(ReceiveStockRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_ADJUST);
        LocationView location = support.writable(ctx, request.locationId());
        Map<Long, Long> quantities = new LinkedHashMap<>();
        request.lines().forEach(line -> quantities.merge(line.variantId(), line.quantity(), Long::sum));
        Map<Long, VariantRef> refs = support.receivableVariants(ctx.merchantId(), quantities.keySet());
        MerchantView merchant = support.merchant(ctx.merchantId());

        Reception r = new Reception(ctx.merchantId(), numbers.next(ctx.merchantId(), ReceptionService.PREFIX),
                location.id());
        r.setCurrency(merchant.currency());
        r.setPricesIncludeTax(merchant.pricesIncludeTax());
        r.setReceptionDate(support.today(merchant));
        r.setPurchaseOrderRef(ReceivingSupport.clean(request.reference()));
        r.setNotes(ReceivingSupport.clean(request.note()));
        r.setStatus(ReceptionStatus.PENDING);
        int position = 0;
        for (Map.Entry<Long, Long> entry : quantities.entrySet()) {
            VariantRef ref = refs.get(entry.getKey());
            ReceptionLine line = new ReceptionLine(ctx.merchantId(), ref.variantId(), ref.sku(), ref.productName());
            line.setPosition(position++);
            line.setUnitOfMeasure(ref.unitOfMeasure());
            line.setExpectedQuantity(entry.getValue());
            r.addLine(line);
        }
        Reception saved = receptions.saveAndFlush(r);
        record(ctx, saved, "CREATED", "Quick receipt: goods booked in without prices");
        Map<Long, long[]> counts = new LinkedHashMap<>();
        saved.getLines().forEach(l -> counts.put(l.getId(), new long[]{l.getExpectedQuantity(), 0}));
        String reference = ReceivingSupport.clean(request.reference()) != null
                ? ReceivingSupport.clean(request.reference()) : saved.getReference();
        return post(ctx, saved, UUID.randomUUID().toString(), saved.getNotes(), counts, reference);
    }

    private static void requireOpen(Reception r) {
        if (!r.getStatus().acceptsGoods()) {
            String state = r.getStatus() == ReceptionStatus.DRAFT
                    ? "still a draft: confirm it with the supplier first"
                    : r.getStatus().name().toLowerCase().replace('_', ' ');
            throw new BusinessRuleException(r.getReference() + " cannot receive goods, it is " + state);
        }
    }

    /**
     * Validates one delivery against what is still expected: per line {received, rejected}. Over-receiving is refused
     * (a delivery that needs more must be corrected in the paperwork first), nothing may be empty, and every line
     * must belong to this reception.
     */
    private static Map<Long, long[]> counts(Reception r, ConfirmReceptionRequest request) {
        Map<Long, ReceptionLine> byId = r.getLines().stream()
                .collect(Collectors.toMap(ReceptionLine::getId, Function.identity()));
        Map<Long, long[]> counts = new LinkedHashMap<>();
        long total = 0;
        for (ConfirmReceptionRequest.Line input : request.lines()) {
            ReceptionLine line = byId.get(input.lineId());
            if (line == null) {
                throw new NotFoundException("Reception line", input.lineId());
            }
            long rejected = input.rejectedQuantity() == null ? 0 : input.rejectedQuantity();
            if (counts.put(line.getId(), new long[]{input.receivedQuantity(), rejected}) != null) {
                throw new BusinessRuleException("The same line (" + line.getSku() + ") is confirmed twice");
            }
            if (input.receivedQuantity() + rejected > line.pendingQuantity()) {
                throw new BusinessRuleException("Too many units for " + line.getSku() + ": only "
                        + line.pendingQuantity() + " still expected, " + (input.receivedQuantity() + rejected)
                        + " entered");
            }
            total += input.receivedQuantity() + rejected;
        }
        if (total == 0) {
            throw new BusinessRuleException("Enter the quantity that arrived for at least one line");
        }
        return counts;
    }

    /**
     * Books one delivery. Per line: the unit cost is fixed the first time the line is received (purchase price plus
     * its share of the expenses, spread over the EXPECTED units, so rejected or missing units never inflate the cost
     * of the good ones) and every later delivery of that line enters at the same cost. Rejected units are recorded
     * but never reach stock. The posting row, the line counters, the status and the stock movements are saved in
     * this one transaction.
     */
    private StockOperationResult post(MerchantContext ctx, Reception r, String key, String note,
                                      Map<Long, long[]> counts, String reference) {
        var figures = ReceptionViews.financials(r).lines();
        String batchId = UUID.randomUUID().toString();
        ReceptionPosting posting = new ReceptionPosting(ctx.merchantId(), r.getId(), key, batchId, note, ctx.email());
        List<GoodsReceiptCommand.Line> goods = new ArrayList<>();
        long received = 0;
        long rejected = 0;
        for (int i = 0; i < r.getLines().size(); i++) {
            ReceptionLine line = r.getLines().get(i);
            long[] count = counts.get(line.getId());
            if (count == null) {
                continue;
            }
            if (line.getUnitLandedCost() == null) {
                line.setUnitLandedCost(figures.get(i).unitLandedCost());
            }
            line.setReceivedQuantity(line.getReceivedQuantity() + count[0]);
            line.setRejectedQuantity(line.getRejectedQuantity() + count[1]);
            posting.addLine(new ReceptionPostingLine(line.getId(), count[0], count[1], line.getUnitLandedCost()));
            if (count[0] > 0) {
                goods.add(new GoodsReceiptCommand.Line(line.getVariantId(), count[0], line.getUnitLandedCost()));
            }
            received += count[0];
            rejected += count[1];
        }
        postings.saveAndFlush(posting);
        Instant now = Instant.now();
        if (r.getFirstPostedAt() == null) {
            r.setFirstPostedAt(now);
        }
        r.setLastPostedAt(now);
        r.setReceivedBy(ctx.email());
        r.setStatus(r.pendingUnits() == 0 ? ReceptionStatus.RECEIVED : ReceptionStatus.PARTIALLY_RECEIVED);
        receptions.saveAndFlush(r);
        record(ctx, r, "RECEIVED", "Received " + received + " unit(s)" + (rejected > 0 ? ", " + rejected
                + " rejected at the dock" : "") + (note == null ? "" : ": " + note)
                + (r.getStatus() == ReceptionStatus.RECEIVED ? ". Reception complete" : ""));
        if (goods.isEmpty()) {
            return new StockOperationResult(batchId, List.of()); // everything was refused: nothing reaches stock
        }
        return stock.postGoodsReceipt(new GoodsReceiptCommand(r.getLocationId(), reference, note,
                Reception.SOURCE, r.getId(), batchId, goods));
    }

    private void record(MerchantContext ctx, Reception reception, String type, String message) {
        events.save(new ReceptionEvent(ctx.merchantId(), reception.getId(), type, message, ctx.email()));
    }
}
