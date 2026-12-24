package com.webmall.inventory.web;

import com.webmall.inventory.api.CountDtos.CountView;
import com.webmall.inventory.api.CountDtos.SnapshotRequest;
import com.webmall.inventory.api.CountDtos.SnapshotSummary;
import com.webmall.inventory.api.CountDtos.SnapshotView;
import com.webmall.inventory.service.InventorySnapshotService;
import com.webmall.inventory.api.CountDtos.RecordCountRequest;
import com.webmall.inventory.api.CountDtos.StartCountRequest;
import com.webmall.inventory.api.InventoryDtos.LotView;
import com.webmall.inventory.api.InventoryDtos.ReceptionRequest;
import com.webmall.inventory.api.InventoryDtos.ReceptionView;
import com.webmall.inventory.api.InventoryDtos.StockView;
import com.webmall.inventory.api.InventoryDtos.InventorySummary;
import com.webmall.inventory.api.TransferDtos.TransferRequest;
import com.webmall.inventory.api.TransferDtos.TransferView;
import com.webmall.inventory.service.InventoryService;
import com.webmall.inventory.service.ReceptionService;
import com.webmall.inventory.service.StockAdjustmentService;
import com.webmall.inventory.service.StockCountService;
import com.webmall.inventory.service.TransferService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Goods receptions and the calculated stock of the authenticated company. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me")
public class InventoryController {

    private final ReceptionService receptions;
    private final InventoryService inventory;
    private final TransferService transfers;
    private final InventorySnapshotService snapshots;
    private final StockCountService counts;
    private final StockAdjustmentService adjustments;

    public InventoryController(ReceptionService receptions, InventoryService inventory, TransferService transfers,
                               StockCountService counts, StockAdjustmentService adjustments, InventorySnapshotService snapshots) {
        this.snapshots = snapshots;
        this.receptions = receptions;
        this.inventory = inventory;
        this.transfers = transfers;
        this.counts = counts;
        this.adjustments = adjustments;
    }

    @GetMapping("/receptions")
    public List<ReceptionView> receptions() {
        return receptions.list();
    }

    @GetMapping("/receptions/{id}")
    public ReceptionView reception(@PathVariable Long id) {
        return receptions.get(id);
    }

    @PostMapping("/receptions")
    @ResponseStatus(HttpStatus.CREATED)
    public ReceptionView createReception(@Valid @RequestBody ReceptionRequest request) {
        return receptions.create(request);
    }

    @PutMapping("/receptions/{id}")
    public ReceptionView updateReception(@PathVariable Long id, @Valid @RequestBody ReceptionRequest request) {
        return receptions.update(id, request);
    }

    @PostMapping("/receptions/{id}/post")
    public ReceptionView postReception(@PathVariable Long id) {
        return receptions.post(id);
    }

    @PostMapping("/receptions/{id}/cancel")
    public ReceptionView cancelReception(@PathVariable Long id) {
        return receptions.cancel(id);
    }

    @GetMapping("/inventory/lots")
    public List<LotView> lots(@RequestParam(required = false) Long branchId,
                              @RequestParam(defaultValue = "false") boolean includeEmpty) {
        return inventory.lots(branchId, includeEmpty);
    }

    @GetMapping("/inventory/summary")
    public List<InventorySummary> summary(@RequestParam(required = false) Long branchId) {
        return inventory.summary(branchId);
    }

    @GetMapping("/inventory/stock")
    public List<StockView> stock(@RequestParam(required = false) Long branchId,
                                 @RequestParam(defaultValue = "false") boolean includeEmpty) {
        return inventory.stock(branchId, includeEmpty);
    }

    @GetMapping("/transfers")
    public List<TransferView> transfers() {
        return transfers.list();
    }

    @GetMapping("/transfers/{id}")
    public TransferView transfer(@PathVariable Long id) {
        return transfers.get(id);
    }

    @PostMapping("/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    public TransferView dispatchTransfer(@Valid @RequestBody TransferRequest request) {
        return transfers.dispatch(request);
    }

    @PostMapping("/transfers/{id}/receive")
    public TransferView receiveTransfer(@PathVariable Long id) {
        return transfers.receive(id);
    }

    @PostMapping("/transfers/{id}/cancel")
    public TransferView cancelTransfer(@PathVariable Long id) {
        return transfers.cancel(id);
    }

    @GetMapping("/inventory/snapshots")
    public List<SnapshotSummary> snapshots(@RequestParam(required = false) Long branchId) {
        return snapshots.list(branchId);
    }

    @GetMapping("/inventory/snapshots/{id}")
    public SnapshotView snapshot(@PathVariable Long id) {
        return snapshots.get(id);
    }

    @PostMapping("/inventory/snapshots")
    @ResponseStatus(HttpStatus.CREATED)
    public Long createSnapshot(@Valid @RequestBody SnapshotRequest request) {
        return snapshots.capture(request.branchId()).getId();
    }

    @GetMapping("/stock-counts")
    public List<CountView> stockCounts() {
        return counts.list();
    }

    @GetMapping("/stock-counts/{id}")
    public CountView stockCount(@PathVariable Long id) {
        return counts.get(id);
    }

    @PostMapping("/stock-counts")
    @ResponseStatus(HttpStatus.CREATED)
    public CountView startStockCount(@Valid @RequestBody StartCountRequest request) {
        return counts.start(request);
    }

    @PutMapping("/stock-counts/{id}/items")
    public CountView recordStockCount(@PathVariable Long id, @Valid @RequestBody RecordCountRequest request) {
        return counts.record(id, request);
    }

    @PostMapping("/stock-counts/{id}/cancel")
    public CountView cancelStockCount(@PathVariable Long id) {
        return counts.cancel(id);
    }

    /** "Balance Stock": posts the adjustment of a finished count. Balancing twice returns the same adjustment. */
    @PostMapping("/stock-counts/{id}/balance")
    public CountView balanceStockCount(@PathVariable Long id) {
        return adjustments.balance(id);
    }
}
