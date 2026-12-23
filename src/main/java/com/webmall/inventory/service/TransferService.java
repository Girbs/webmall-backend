package com.webmall.inventory.service;

import com.webmall.branch.api.BranchLookup;
import com.webmall.catalog.domain.Product;
import com.webmall.catalog.service.ProductLookup;
import com.webmall.inventory.api.TransferDtos.TransferLineRequest;
import com.webmall.inventory.api.TransferDtos.TransferLineView;
import com.webmall.inventory.api.TransferDtos.TransferRequest;
import com.webmall.inventory.api.TransferDtos.TransferView;
import com.webmall.inventory.domain.ReceptionLine;
import com.webmall.inventory.domain.ReceptionSource;
import com.webmall.inventory.domain.StockTransfer;
import com.webmall.inventory.domain.StockTransferLine;
import com.webmall.inventory.domain.TransferStatus;
import com.webmall.inventory.repository.ReceptionLineRepository;
import com.webmall.inventory.repository.StockTransferRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.BranchScope;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextHolder;
import com.webmall.shared.security.Permission;
import com.webmall.shared.sequence.DocumentNumbers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Moves stock between two branches of the company. Dispatching takes the quantities out of the oldest lots of the
 * source branch (FIFO) in one transaction, under row locks, so two requests can never take the same units. The stock is
 * "in transit" until the destination receives it, which creates the new lots there. Sending needs TRANSFER_MANAGE in the
 * source branch, receiving needs it in the destination branch.
 */
@Service
public class TransferService {

    private static final String PREFIX = "TRF";

    private final StockTransferRepository transfers;
    private final ReceptionLineRepository lots;
    private final ProductLookup products;
    private final BranchLookup branchLookup;
    private final StockLedger ledger;
    private final BranchStockGuard guard;
    private final GeneratedReceptions generated;
    private final DocumentNumbers numbers;
    private final AccessPolicy accessPolicy;

    public TransferService(StockTransferRepository transfers, ReceptionLineRepository lots, ProductLookup products,
                           BranchLookup branchLookup, StockLedger ledger, BranchStockGuard guard,
                           GeneratedReceptions generated, DocumentNumbers numbers, AccessPolicy accessPolicy) {
        this.transfers = transfers;
        this.lots = lots;
        this.products = products;
        this.branchLookup = branchLookup;
        this.ledger = ledger;
        this.guard = guard;
        this.generated = generated;
        this.numbers = numbers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<TransferView> list() {
        CompanyContext ctx = CompanyContextHolder.require();
        BranchScope scope = accessPolicy.branchScope(Permission.TRANSFER_VIEW);
        List<StockTransfer> found = scope.all()
                ? transfers.findByCompanyIdOrderByDispatchedAtDescIdDesc(ctx.companyId())
                : transfers.findTouching(ctx.companyId(), scope.branchIds());
        return found.stream().map(TransferService::toView).toList();
    }

    @Transactional(readOnly = true)
    public TransferView get(Long id) {
        CompanyContext ctx = CompanyContextHolder.require();
        StockTransfer transfer = transfers.findByIdAndCompanyId(id, ctx.companyId())
                .orElseThrow(() -> new NotFoundException("Transfer", id));
        BranchScope scope = accessPolicy.branchScope(Permission.TRANSFER_VIEW);
        if (!scope.contains(transfer.getSourceBranchId()) && !scope.contains(transfer.getDestinationBranchId())) {
            throw new com.webmall.shared.exception.ForbiddenException("You do not work in either branch of this transfer");
        }
        return toView(transfer);
    }

    /**
     * Sends stock. For each product the lots of the source branch are locked and drained oldest first (FIFO); products
     * are processed in ascending id order so two concurrent transfers can never wait on each other. When the stock is
     * not enough nothing is written.
     */
    @Transactional
    public TransferView dispatch(TransferRequest request) {
        CompanyContext ctx = accessPolicy.requireBranchPermission(Permission.TRANSFER_MANAGE, request.sourceBranchId());
        if (request.sourceBranchId().equals(request.destinationBranchId())) {
            throw new BusinessRuleException("The source and destination branches must be different");
        }
        Set<Long> active = branchLookup.activeBranchIds(ctx.companyId(),
                Set.of(request.sourceBranchId(), request.destinationBranchId()));
        if (active.size() != 2) {
            throw new BusinessRuleException("Both branches must exist and be active");
        }
        guard.enter(ctx.companyId(), request.sourceBranchId());
        Map<Long, BigDecimal> wanted = new TreeMap<>();
        Map<Long, Product> byId = products.byIds(ctx.companyId(),
                request.lines().stream().map(TransferLineRequest::productId).toList());
        for (TransferLineRequest line : request.lines()) {
            Product product = byId.get(line.productId());
            if (product == null) {
                throw new NotFoundException("Product", line.productId());
            }
            if (!product.isActive()) {
                throw new BusinessRuleException("Product " + product.getSku() + " is inactive");
            }
            wanted.merge(product.getId(), Quantities.forProduct(product, line.quantity()), BigDecimal::add);
        }

        StockTransfer transfer = new StockTransfer();
        transfer.setCompanyId(ctx.companyId());
        transfer.setSourceBranchId(request.sourceBranchId());
        transfer.setDestinationBranchId(request.destinationBranchId());
        transfer.setReference(numbers.next(ctx.companyId(), PREFIX));
        transfer.setDispatchedAt(Instant.now());
        transfer.setNotes(request.notes() == null || request.notes().isBlank() ? null : request.notes().trim());

        for (Map.Entry<Long, BigDecimal> entry : wanted.entrySet()) {
            BigDecimal remaining = entry.getValue();
            for (LotBalance balance : ledger.lockAndBalance(ctx.companyId(), request.sourceBranchId(), entry.getKey())) {
                if (remaining.signum() == 0) {
                    break;
                }
                if (balance.isEmpty()) {
                    continue;
                }
                BigDecimal take = balance.onHand().min(remaining);
                StockTransferLine line = new StockTransferLine();
                line.setCompanyId(ctx.companyId());
                line.setSourceBranchId(request.sourceBranchId());
                line.setDestinationBranchId(request.destinationBranchId());
                line.setProductId(entry.getKey());
                line.setSourceStockId(balance.lot().getId());
                line.setQuantity(take);
                transfer.addLine(line);
                remaining = remaining.subtract(take);
            }
            if (remaining.signum() > 0) {
                throw new BusinessRuleException("Not enough stock of " + byId.get(entry.getKey()).getSku()
                        + " in the source branch: " + remaining.stripTrailingZeros().toPlainString() + " short");
            }
        }
        return toView(transfers.saveAndFlush(transfer));
    }


    /** Receiving twice is harmless: the second call returns the transfer as it already is. */
    @Transactional
    public TransferView receive(Long id) {
        StockTransfer transfer = lock(id);
        accessPolicy.requireBranchPermission(Permission.TRANSFER_MANAGE, transfer.getDestinationBranchId());
        if (transfer.getStatus() == TransferStatus.RECEIVED) {
            return toView(transfer);
        }
        if (transfer.getStatus() == TransferStatus.CANCELLED) {
            throw new BusinessRuleException("A cancelled transfer cannot be received");
        }
        if (branchLookup.activeBranchIds(transfer.getCompanyId(), Set.of(transfer.getDestinationBranchId())).isEmpty()) {
            throw new BusinessRuleException("The destination branch is inactive");
        }
        guard.enter(transfer.getCompanyId(), transfer.getDestinationBranchId());
        Map<Long, ReceptionLine> sources = lots.findByCompanyIdAndIdIn(transfer.getCompanyId(),
                        transfer.getLines().stream().map(StockTransferLine::getSourceStockId).toList())
                .stream().collect(Collectors.toMap(ReceptionLine::getId, Function.identity()));
        List<GeneratedReceptions.NewLot> newLots = new ArrayList<>();
        for (StockTransferLine line : transfer.getLines()) {
            ReceptionLine source = sources.get(line.getSourceStockId());
            // the lot keeps its cost, supplier, lot code and expiry: it is the same goods in another place
            newLots.add(new GeneratedReceptions.NewLot(line.getProductId(), source.getSupplierId(), line.getQuantity(),
                    source.getUnitCost(), source.getLotCode(), source.getExpiryDate()));
        }
        List<ReceptionLine> created = generated.post(transfer.getCompanyId(), transfer.getDestinationBranchId(),
                ReceptionSource.TRANSFER, "Transfer " + transfer.getReference(), newLots);
        for (int i = 0; i < transfer.getLines().size(); i++) {
            transfer.getLines().get(i).setDestinationStockId(created.get(i).getId());
        }
        transfer.setStatus(TransferStatus.RECEIVED);
        transfer.setReceivedAt(Instant.now());
        return toView(transfers.saveAndFlush(transfer));
    }

    /** Only stock still in transit can be called back: it returns to the source lots it came from. */
    @Transactional
    public TransferView cancel(Long id) {
        StockTransfer transfer = lock(id);
        accessPolicy.requireBranchPermission(Permission.TRANSFER_MANAGE, transfer.getSourceBranchId());
        if (transfer.getStatus() == TransferStatus.CANCELLED) {
            return toView(transfer);
        }
        if (transfer.getStatus() == TransferStatus.RECEIVED) {
            throw new BusinessRuleException("A received transfer cannot be cancelled; send the stock back with a new transfer");
        }
        guard.enter(transfer.getCompanyId(), transfer.getSourceBranchId());
        transfer.setStatus(TransferStatus.CANCELLED);
        return toView(transfers.saveAndFlush(transfer));
    }

    private StockTransfer lock(Long id) {
        CompanyContext ctx = CompanyContextHolder.require();
        return transfers.findForUpdate(id, ctx.companyId()).orElseThrow(() -> new NotFoundException("Transfer", id));
    }

    static TransferView toView(StockTransfer t) {
        List<TransferLineView> lines = t.getLines().stream()
                .map(l -> new TransferLineView(l.getId(), l.getProductId(), l.getSourceStockId(), l.getDestinationStockId(),
                        l.getQuantity()))
                .toList();
        return new TransferView(t.getId(), t.getReference(), t.getSourceBranchId(), t.getDestinationBranchId(),
                t.getStatus(), t.getDispatchedAt(), t.getReceivedAt(), t.getNotes(), lines, t.getUpdatedAt(), t.getVersion());
    }
}

