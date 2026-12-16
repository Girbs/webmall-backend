package com.webmall.stock.web;

import com.webmall.catalog.api.VariantRef;
import com.webmall.shared.api.PageView;
import com.webmall.stock.api.AdjustStockRequest;
import com.webmall.stock.api.CountStockRequest;
import com.webmall.stock.api.MovementView;
import com.webmall.stock.api.ReorderLevelRequest;
import com.webmall.stock.api.StockOperationResult;
import com.webmall.stock.api.StockOverviewView;
import com.webmall.stock.api.StockView;
import com.webmall.stock.api.TransferStockRequest;
import com.webmall.stock.api.TransferView;
import com.webmall.stock.api.ValuationView;
import com.webmall.stock.domain.MovementType;
import com.webmall.stock.domain.TransferStatus;
import com.webmall.stock.service.StockQueryService;
import com.webmall.stock.service.StockService;
import com.webmall.stock.service.StockTransferService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Stock of the authenticated merchant. The merchant comes from the security context, not the URL. Receiving goods
 * (/receipts and the /receptions documents) lives in the receiving module, which posts into this one.
 */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/stock")
public class StockController {

    private final StockService stock;
    private final StockQueryService queries;
    private final StockTransferService transfers;

    public StockController(StockService stock, StockQueryService queries, StockTransferService transfers) {
        this.stock = stock;
        this.queries = queries;
        this.transfers = transfers;
    }

    @GetMapping
    public PageView<StockView> list(@RequestParam(required = false) Long locationId,
                                    @RequestParam(required = false) String search,
                                    @RequestParam(defaultValue = "false") boolean lowOnly,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        return queries.list(locationId, search, lowOnly, page, size);
    }

    /** status: ALL, OUT, LOW, IN or ATTENTION (at or below the alert level). */
    @GetMapping("/overview")
    public PageView<StockOverviewView> overview(@RequestParam(required = false) Long locationId,
                                                @RequestParam(required = false) String search,
                                                @RequestParam(required = false) Long categoryId,
                                                @RequestParam(required = false) Long productId,
                                                @RequestParam(defaultValue = "ALL") String status,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "20") int size) {
        return queries.overview(locationId, search, categoryId, productId, status, page, size);
    }

    /** What the stock is worth at its weighted average cost. Only for roles that may see costs. */
    @GetMapping("/valuation")
    public ValuationView valuation(@RequestParam(required = false) Long locationId) {
        return queries.valuation(locationId);
    }

    @GetMapping("/low")
    public List<StockView> low(@RequestParam(required = false) Long locationId) {
        return queries.low(locationId);
    }

    @GetMapping("/movements")
    public PageView<MovementView> movements(@RequestParam(required = false) Long locationId,
                                            @RequestParam(required = false) Long variantId,
                                            @RequestParam(required = false) MovementType type,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        return queries.history(locationId, variantId, type, page, size);
    }

    @GetMapping("/variants")
    public PageView<VariantRef> variants(@RequestParam(required = false) String search,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        return queries.variants(search, page, size);
    }

    @PostMapping("/adjustments")
    public StockOperationResult adjust(@Valid @RequestBody AdjustStockRequest request) {
        return stock.adjust(request);
    }

    @PostMapping("/counts")
    public StockOperationResult count(@Valid @RequestBody CountStockRequest request) {
        return stock.count(request);
    }

    @PutMapping("/locations/{locationId}/variants/{variantId}/reorder-level")
    public StockView reorderLevel(@PathVariable Long locationId, @PathVariable Long variantId,
                                  @Valid @RequestBody ReorderLevelRequest request) {
        return stock.setReorderLevel(locationId, variantId, request);
    }

    @GetMapping("/transfers")
    public PageView<TransferView> transfers(@RequestParam(required = false) Long locationId,
                                            @RequestParam(required = false) TransferStatus status,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        return transfers.list(locationId, status, page, size);
    }

    @GetMapping("/transfers/{id}")
    public TransferView transfer(@PathVariable Long id) {
        return transfers.get(id);
    }

    /** receiveImmediately=false keeps the stock "in transit" until the destination confirms it. */
    @PostMapping("/transfers")
    public TransferView createTransfer(@Valid @RequestBody TransferStockRequest request) {
        return transfers.create(request);
    }

    @PostMapping("/transfers/{id}/receive")
    public TransferView receiveTransfer(@PathVariable Long id) {
        return transfers.receive(id);
    }

    @PostMapping("/transfers/{id}/cancel")
    public TransferView cancelTransfer(@PathVariable Long id) {
        return transfers.cancel(id);
    }
}
