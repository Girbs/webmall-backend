package com.webmall.receiving.web;

import com.webmall.receiving.api.ConfirmReceptionRequest;
import com.webmall.receiving.api.Financials;
import com.webmall.receiving.api.ReasonRequest;
import com.webmall.receiving.api.ReceptionRequest;
import com.webmall.receiving.api.ReceptionSummary;
import com.webmall.receiving.api.ReceptionView;
import com.webmall.receiving.domain.ReceptionStatus;
import com.webmall.receiving.service.ReceptionPostingService;
import com.webmall.receiving.service.ReceptionService;
import com.webmall.shared.api.PageView;
import com.webmall.stock.api.ReceiveStockRequest;
import com.webmall.stock.api.StockOperationResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Goods receipts of the authenticated merchant. The merchant comes from the security context, not the URL. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me")
public class ReceptionController {

    private final ReceptionService receptions;
    private final ReceptionPostingService posting;

    public ReceptionController(ReceptionService receptions, ReceptionPostingService posting) {
        this.receptions = receptions;
        this.posting = posting;
    }

    @GetMapping("/receptions")
    public PageView<ReceptionSummary> list(@RequestParam(required = false) Long locationId,
                                           @RequestParam(required = false) ReceptionStatus status,
                                           @RequestParam(required = false) Long supplierId,
                                           @RequestParam(required = false) String search,
                                           @RequestParam(defaultValue = "false") boolean open,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return receptions.list(locationId, status, supplierId, search, open, page, size);
    }

    @GetMapping("/receptions/{id}")
    public ReceptionView get(@PathVariable Long id) {
        return receptions.get(id);
    }

    /** The money figures of a form that is not saved yet (landed cost, margin, ROI ...), computed on the server. */
    @PostMapping("/receptions/preview")
    public Financials preview(@Valid @RequestBody ReceptionRequest request) {
        return receptions.preview(request);
    }

    @PostMapping("/receptions")
    @ResponseStatus(HttpStatus.CREATED)
    public ReceptionView create(@Valid @RequestBody ReceptionRequest request) {
        return receptions.create(request);
    }

    @PutMapping("/receptions/{id}")
    public ReceptionView update(@PathVariable Long id, @Valid @RequestBody ReceptionRequest request) {
        return receptions.update(id, request);
    }

    @PostMapping("/receptions/{id}/submit")
    public ReceptionView submit(@PathVariable Long id) {
        return receptions.submit(id);
    }

    @PostMapping("/receptions/{id}/cancel")
    public ReceptionView cancel(@PathVariable Long id, @Valid @RequestBody ReasonRequest request) {
        return receptions.cancel(id, request.reason());
    }

    /** Confirms a delivery. The same idempotency key sent twice counts the goods once. */
    @PostMapping("/receptions/{id}/confirm")
    public ReceptionView confirm(@PathVariable Long id, @Valid @RequestBody ConfirmReceptionRequest request) {
        return posting.confirm(id, request);
    }

    @PostMapping("/receptions/{id}/close")
    public ReceptionView close(@PathVariable Long id, @Valid @RequestBody ReasonRequest request) {
        return posting.closeShort(id, request.reason());
    }

    /** Quick receive: books units in without prices (creates and confirms a reception in one step). */
    @PostMapping("/stock/receipts")
    public StockOperationResult quickReceive(@Valid @RequestBody ReceiveStockRequest request) {
        return posting.quickReceive(request);
    }
}
