package com.webmall.inventory.service;

import com.webmall.branch.api.BranchLookup;
import com.webmall.catalog.domain.Product;
import com.webmall.catalog.service.ProductLookup;
import com.webmall.catalog.service.SupplierLookup;
import com.webmall.company.api.CompanyLookup;
import com.webmall.company.api.CompanyView;
import com.webmall.company.api.SaleAmounts;
import com.webmall.inventory.api.InventoryDtos.ReceptionLineRequest;
import com.webmall.inventory.api.InventoryDtos.ReceptionLineView;
import com.webmall.inventory.api.InventoryDtos.ReceptionRequest;
import com.webmall.inventory.api.InventoryDtos.ReceptionView;
import com.webmall.inventory.domain.Reception;
import com.webmall.inventory.domain.ReceptionLine;
import com.webmall.inventory.domain.ReceptionSource;
import com.webmall.inventory.domain.ReceptionStatus;
import com.webmall.inventory.repository.ReceptionRepository;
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
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Goods receptions entered by people (source PURCHASE). A reception is edited as a DRAFT, then POSTED: posting turns
 * each line into a stock lot, which is what every other inventory module works from. Authority is per branch: a
 * person may only receive into the branches where their role holds RECEPTION_MANAGE.
 */
@Service
public class ReceptionService {

    private static final String PREFIX = "RCV";

    private final ReceptionRepository receptions;
    private final CompanyLookup companies;
    private final ProductLookup products;
    private final SupplierLookup suppliers;
    private final BranchLookup branchLookup;
    private final StockLedger ledger;
    private final BranchStockGuard guard;
    private final DocumentNumbers numbers;
    private final AccessPolicy accessPolicy;

    public ReceptionService(ReceptionRepository receptions, ProductLookup products, SupplierLookup suppliers,
                            BranchLookup branchLookup, StockLedger ledger, BranchStockGuard guard,
                            DocumentNumbers numbers, AccessPolicy accessPolicy, CompanyLookup companies) {
        this.companies = companies;
        this.receptions = receptions;
        this.products = products;
        this.suppliers = suppliers;
        this.branchLookup = branchLookup;
        this.ledger = ledger;
        this.guard = guard;
        this.numbers = numbers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<ReceptionView> list() {
        CompanyContext ctx = CompanyContextHolder.require();
        BranchScope scope = accessPolicy.branchScope(Permission.RECEPTION_VIEW);
        List<Reception> found = scope.all()
                ? receptions.findByCompanyIdOrderByReceivedAtDescIdDesc(ctx.companyId())
                : receptions.findByCompanyIdAndBranchIdInOrderByReceivedAtDescIdDesc(ctx.companyId(), scope.branchIds());
        if (found.isEmpty()) return List.of();
        CompanyView company = companies.getView(ctx.companyId());
        var catalog = products.byIds(ctx.companyId(), found.stream().flatMap(r -> r.getLines().stream())
                .map(ReceptionLine::getProductId).distinct().toList());
        return found.stream().map(r -> toView(r, company, catalog)).toList();
    }

    @Transactional(readOnly = true)
    public ReceptionView get(Long id) {
        CompanyContext ctx = CompanyContextHolder.require();
        Reception reception = load(ctx.companyId(), id);
        accessPolicy.requireBranchPermission(Permission.RECEPTION_VIEW, reception.getBranchId());
        return toView(reception);
    }

    @Transactional
    public ReceptionView create(ReceptionRequest request) {
        CompanyContext ctx = accessPolicy.requireBranchPermission(Permission.RECEPTION_MANAGE, request.branchId());
        if (branchLookup.activeBranchIds(ctx.companyId(), Set.of(request.branchId())).isEmpty()) {
            throw new BusinessRuleException("The branch does not exist or is inactive");
        }
        Reception reception = new Reception();
        reception.setCompanyId(ctx.companyId());
        reception.setBranchId(request.branchId());
        reception.setReference(numbers.next(ctx.companyId(), PREFIX));
        reception.setSourceType(ReceptionSource.PURCHASE);
        applyHeader(reception, request);
        replaceLines(reception, request.lines());
        return toView(receptions.save(reception));
    }

    /** Only a DRAFT can be edited, and its branch never changes. */
    @Transactional
    public ReceptionView update(Long id, ReceptionRequest request) {
        Reception reception = lockForChange(id);
        if (request.version() == null || !request.version().equals(reception.getVersion())) {
            throw new BusinessRuleException("This reception was changed by someone else. Reload and retry.");
        }
        if (!reception.isDraft()) {
            throw new BusinessRuleException("Only a draft reception can be edited");
        }
        if (!reception.getBranchId().equals(request.branchId())) {
            throw new BusinessRuleException("A reception cannot move to another branch");
        }
        applyHeader(reception, request);
        replaceLines(reception, request.lines());
        return toView(receptions.saveAndFlush(reception));
    }

    /** Posting twice is harmless: the second call returns the already posted reception. */
    @Transactional
    public ReceptionView post(Long id) {
        Reception reception = lockForChange(id);
        if (reception.getStatus() == ReceptionStatus.POSTED) {
            return toView(reception);
        }
        if (reception.getStatus() == ReceptionStatus.CANCELLED) {
            throw new BusinessRuleException("A cancelled reception cannot be posted");
        }
        guard.enter(reception.getCompanyId(), reception.getBranchId());
        if (branchLookup.activeBranchIds(reception.getCompanyId(), Set.of(reception.getBranchId())).isEmpty()) {
            throw new BusinessRuleException("The branch is inactive");
        }
        var posting = products.byIds(reception.getCompanyId(),reception.getLines().stream().map(ReceptionLine::getProductId).toList());
        for (ReceptionLine line : reception.getLines()) {
            Product product = posting.get(line.getProductId());
            if ("SERIAL".equals(product.getTracking())) line.setSerialKey(line.getLotCode().toUpperCase(java.util.Locale.ROOT));
            if (!"PHYSICAL".equals(product.getProductType())) throw new BusinessRuleException("Only physical products can be received");
            if (!product.isActive()) {
                throw new BusinessRuleException("Product " + product.getSku() + " is inactive");
            }
        }
        reception.setStatus(ReceptionStatus.POSTED);
        return toView(receptions.saveAndFlush(reception));
    }

    /**
     * A draft is simply discarded. A posted reception can be cancelled only while none of its lots has been used: the
     * lots of each product are locked first (in product order) so a sale cannot slip in between the check and the
     * cancellation.
     */
    @Transactional
    public ReceptionView cancel(Long id) {
        Reception reception = lockForChange(id);
        if (reception.getStatus() == ReceptionStatus.CANCELLED) {
            return toView(reception);
        }
        if (reception.getSourceType() != ReceptionSource.PURCHASE) {
            throw new BusinessRuleException("Only purchase receptions can be cancelled; undo the transfer or adjustment instead");
        }
        if (reception.getStatus() == ReceptionStatus.POSTED) {
            guard.enter(reception.getCompanyId(), reception.getBranchId());
            Set<Long> productIds = new TreeSet<>();
            reception.getLines().forEach(l -> productIds.add(l.getProductId()));
            for (Long productId : productIds) {
                ledger.lockAndBalance(reception.getCompanyId(), reception.getBranchId(), productId);
            }
            if (ledger.anyConsumed(reception.getCompanyId(), reception.getLines())) {
                throw new BusinessRuleException("Part of this reception has already been sold or moved and cannot be cancelled");
            }
        }
        reception.setStatus(ReceptionStatus.CANCELLED);
        return toView(receptions.saveAndFlush(reception));
    }

    /** Row-locks the reception and checks the caller may change it in its branch. */
    private Reception lockForChange(Long id) {
        CompanyContext ctx = CompanyContextHolder.require();
        Reception reception = receptions.findForUpdate(id, ctx.companyId())
                .orElseThrow(() -> new NotFoundException("Reception", id));
        accessPolicy.requireBranchPermission(Permission.RECEPTION_MANAGE, reception.getBranchId());
        return reception;
    }

    private Reception load(Long companyId, Long id) {
        return receptions.findByIdAndCompanyId(id, companyId).orElseThrow(() -> new NotFoundException("Reception", id));
    }

    private void applyHeader(Reception reception, ReceptionRequest request) {
        Instant receivedAt = request.receivedAt() == null ? Instant.now() : request.receivedAt();
        if (receivedAt.isAfter(Instant.now().plusSeconds(300))) {
            throw new BusinessRuleException("The reception date cannot be in the future");
        }
        reception.setReceivedAt(receivedAt);
        reception.setNotes(request.notes() == null || request.notes().isBlank() ? null : request.notes().trim());
    }

    private void replaceLines(Reception reception, List<ReceptionLineRequest> requested) {
        reception.getLines().clear();
        var catalog = products.receiving(reception.getCompanyId(),requested.stream().map(ReceptionLineRequest::productId).toList());
        var serials = new java.util.HashSet<String>();
        for (ReceptionLineRequest r : requested) {
            Product product = catalog.get(r.productId());
            if (product==null) throw new NotFoundException("Product",r.productId());
            if (!"NONE".equals(product.getTracking()) && (r.lotCode()==null || r.lotCode().isBlank()))
                throw new BusinessRuleException("Enter the lot or serial number for "+product.getSku());
            if ("SERIAL".equals(product.getTracking()) && (r.quantity().compareTo(BigDecimal.ONE)!=0
                    || !serials.add(r.lotCode().trim().toUpperCase(java.util.Locale.ROOT))))
                throw new BusinessRuleException("Enter each unique serial number on its own line with quantity one.");
            if (!"PHYSICAL".equals(product.getProductType())) throw new BusinessRuleException("Only physical products can be received");
            if (!product.isActive()) {
                throw new BusinessRuleException("Product " + product.getSku() + " is inactive");
            }
            if (r.supplierId() != null && !suppliers.require(reception.getCompanyId(), r.supplierId()).isActive()) {
                throw new BusinessRuleException("The supplier is inactive");
            }
            BigDecimal quantity = Quantities.forProduct(product, r.quantity());
            ReceptionLine line = new ReceptionLine();
            line.setCompanyId(reception.getCompanyId());
            line.setBranchId(reception.getBranchId());
            line.setProductId(product.getId());
            line.setSupplierId(r.supplierId());
            line.setQuantityReceived(quantity);
            line.setUnitCost(Quantities.cost(r.unitCost()));
            line.setLotCode(r.lotCode() == null || r.lotCode().isBlank() ? null : r.lotCode().trim());
            line.setExpiryDate(r.expiryDate());
            reception.addLine(line);
        }
    }

    private ReceptionView toView(Reception r) {
        var catalog = products.byIds(r.getCompanyId(), r.getLines().stream().map(ReceptionLine::getProductId).toList());
        return toView(r, companies.getView(r.getCompanyId()), catalog);
    }

    /** Projection on original document quantities at current prices, independent of subsequent stock movements. */
    private static ReceptionView toView(Reception r, CompanyView company, java.util.Map<Long, Product> catalog) {
        var lines = r.getLines().stream().map(l -> {
            Product p = catalog.get(l.getProductId());
            BigDecimal quantity = l.getQuantityReceived();
            var projection = SaleAmounts.of(quantity.multiply(p.getSalePrice()), company);
            return new ReceptionLineView(l.getId(), l.getProductId(), l.getSupplierId(), quantity, l.getUnitCost(),
                    l.getLotCode(), l.getExpiryDate(), p.getSku(), p.getName(), p.getUnit().name(), p.getSalePrice(),
                    projection.net(), projection.tax(), projection.net().subtract(quantity.multiply(l.getUnitCost())),p.getParentId());
        }).toList();
        BigDecimal cost = lines.stream().map(l -> l.quantity().multiply(l.unitCost())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal net = lines.stream().map(ReceptionLineView::expectedRevenue).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new ReceptionView(r.getId(), r.getReference(), r.getBranchId(), r.getSourceType(), r.getStatus(),
                r.getReceivedAt(), r.getNotes(), lines, cost, r.getUpdatedAt(), r.getVersion(), net, net.subtract(cost));
    }
}
