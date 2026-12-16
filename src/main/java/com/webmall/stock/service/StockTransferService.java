package com.webmall.stock.service;

import com.webmall.catalog.api.VariantRef;
import com.webmall.location.api.LocationView;
import com.webmall.shared.api.PageView;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import com.webmall.shared.sequence.DocumentNumbers;
import com.webmall.stock.api.TransferStockRequest;
import com.webmall.stock.api.TransferView;
import com.webmall.stock.domain.StockTransfer;
import com.webmall.stock.domain.StockTransferLine;
import com.webmall.stock.domain.TransferStatus;
import com.webmall.stock.repository.StockTransferRepository;
import com.webmall.stock.service.StockOperations.Applied;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Transfers between locations. Sending takes the units out of the source at its average cost; they are "in transit"
 * until the destination confirms the arrival (or the sender cancels and they return). {@code receiveImmediately}
 * does both steps in one transaction. The transfer row is locked while it changes state, so a transfer can be
 * received or cancelled once only.
 */
@Service
public class StockTransferService {

    static final String PREFIX = "TRF";

    private final StockOperations operations;
    private final StockSupport support;
    private final StockTransferRepository transfers;
    private final DocumentNumbers numbers;
    private final AccessPolicy accessPolicy;

    public StockTransferService(StockOperations operations, StockSupport support, StockTransferRepository transfers,
                                DocumentNumbers numbers, AccessPolicy accessPolicy) {
        this.operations = operations;
        this.support = support;
        this.transfers = transfers;
        this.numbers = numbers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional
    public TransferView create(TransferStockRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_TRANSFER);
        if (request.fromLocationId().equals(request.toLocationId())) {
            throw new BusinessRuleException("Choose two different locations for a transfer");
        }
        LocationView from = support.writable(ctx, request.fromLocationId());
        LocationView to = support.writable(ctx, request.toLocationId());
        Map<Long, Long> quantities = StockSupport.mergeLines(request.lines());
        Map<Long, VariantRef> refs = support.requireVariants(ctx.merchantId(), quantities.keySet());
        Map<Long, String> labels = refs.values().stream()
                .collect(Collectors.toMap(VariantRef::variantId, VariantRef::sku));
        boolean immediate = request.receiveImmediately() == null || request.receiveImmediately();

        StockTransfer transfer = new StockTransfer(ctx.merchantId(), numbers.next(ctx.merchantId(), PREFIX),
                from.id(), to.id());
        transfer.setExternalRef(StockSupport.clean(request.reference()));
        transfer.setNote(StockSupport.clean(request.note()));
        transfer.setDispatchedBy(ctx.email());
        quantities.forEach((variantId, quantity) -> transfer.addLine(
                new StockTransferLine(ctx.merchantId(), variantId, quantity, BigDecimal.ZERO)));
        transfers.saveAndFlush(transfer); // the movements need the transfer id as their source

        String batchId = UUID.randomUUID().toString();
        List<Applied> done = new ArrayList<>();
        String note = transfer.getNote();
        Map<Long, BigDecimal> costs = immediate
                ? operations.transferNow(ctx, from.id(), to.id(), quantities, labels, transfer.getReference(), note,
                        batchId, StockTransfer.SOURCE, transfer.getId(), done)
                : operations.dispatch(ctx, from.id(), quantities, labels, transfer.getReference(), note, batchId,
                        StockTransfer.SOURCE, transfer.getId(), done);
        transfer.getLines().forEach(line -> line.setUnitCost(costs.get(line.getVariantId())));
        if (immediate) {
            transfer.setStatus(TransferStatus.RECEIVED);
            transfer.setReceivedAt(Instant.now());
            transfer.setReceivedBy(ctx.email());
        }
        return view(ctx, transfers.saveAndFlush(transfer));
    }

    /** The destination confirms the units arrived. They enter its stock at the cost they left the source with. */
    @Transactional
    public TransferView receive(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_ADJUST);
        StockTransfer transfer = transfers.findForUpdate(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("Transfer", id));
        support.writable(ctx, transfer.getToLocationId());
        requireInTransit(transfer, "received");
        land(ctx, transfer, transfer.getToLocationId(), null);
        transfer.setStatus(TransferStatus.RECEIVED);
        transfer.setReceivedAt(Instant.now());
        transfer.setReceivedBy(ctx.email());
        return view(ctx, transfers.saveAndFlush(transfer));
    }

    /** The sender calls the transfer off while it is in transit: the units go back to the source. */
    @Transactional
    public TransferView cancel(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_TRANSFER);
        StockTransfer transfer = transfers.findForUpdate(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("Transfer", id));
        support.writable(ctx, transfer.getFromLocationId());
        requireInTransit(transfer, "cancelled");
        land(ctx, transfer, transfer.getFromLocationId(), "CANCELLED");
        transfer.setStatus(TransferStatus.CANCELLED);
        transfer.setCancelledAt(Instant.now());
        transfer.setCancelledBy(ctx.email());
        return view(ctx, transfers.saveAndFlush(transfer));
    }

    @Transactional(readOnly = true)
    public TransferView get(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_VIEW);
        StockTransfer transfer = transfers.findByIdAndMerchantId(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("Transfer", id));
        if (!ctx.canAccessLocation(transfer.getFromLocationId())
                && !ctx.canAccessLocation(transfer.getToLocationId())) {
            throw new NotFoundException("Transfer", id);
        }
        return view(ctx, transfer);
    }

    @Transactional(readOnly = true)
    public PageView<TransferView> list(Long locationId, TransferStatus status, int page, int size) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_VIEW);
        Map<Long, LocationView> places = support.readable(ctx, locationId);
        int safeSize = Math.min(Math.max(size, 1), 100);
        if (places.isEmpty()) {
            return new PageView<>(List.of(), 0, safeSize, 0, 0);
        }
        Page<StockTransfer> found = transfers.search(ctx.merchantId(), places.keySet(), status,
                PageRequest.of(Math.max(page, 0), safeSize));
        Map<Long, VariantRef> refs = support.variants(ctx.merchantId(), found.getContent().stream()
                .flatMap(t -> t.getLines().stream()).map(StockTransferLine::getVariantId).distinct().toList());
        Map<Long, LocationView> all = support.locationsById(ctx.merchantId());
        List<TransferView> content = found.getContent().stream()
                .map(t -> support.transferView(ctx, t, refs, all)).toList();
        return new PageView<>(content, found.getNumber(), found.getSize(), found.getTotalElements(),
                found.getTotalPages());
    }

    /** Puts the transfer's units into {@code locationId} at the cost they left the source with. */
    private void land(MerchantContext ctx, StockTransfer transfer, Long locationId, String reason) {
        Map<Long, Long> quantities = new LinkedHashMap<>();
        Map<Long, BigDecimal> costs = new LinkedHashMap<>();
        transfer.getLines().forEach(l -> {
            quantities.put(l.getVariantId(), l.getQuantity());
            costs.put(l.getVariantId(), l.getUnitCost());
        });
        Map<Long, String> labels = support.variants(ctx.merchantId(), quantities.keySet()).values().stream()
                .collect(Collectors.toMap(VariantRef::variantId, VariantRef::sku));
        operations.arrive(ctx, locationId, quantities, costs, labels, reason, transfer.getReference(), null,
                UUID.randomUUID().toString(), StockTransfer.SOURCE, transfer.getId(), new ArrayList<>());
    }

    private static void requireInTransit(StockTransfer transfer, String action) {
        if (transfer.getStatus() != TransferStatus.DISPATCHED) {
            throw new BusinessRuleException("Transfer " + transfer.getReference() + " is already "
                    + transfer.getStatus().name().toLowerCase() + " and cannot be " + action);
        }
    }

    private TransferView view(MerchantContext ctx, StockTransfer transfer) {
        Map<Long, VariantRef> refs = support.variants(ctx.merchantId(),
                transfer.getLines().stream().map(StockTransferLine::getVariantId).toList());
        return support.transferView(ctx, transfer, refs, support.locationsById(ctx.merchantId()));
    }
}
