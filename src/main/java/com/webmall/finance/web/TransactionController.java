package com.webmall.finance.web;

import com.webmall.finance.api.ReverseRequest;
import com.webmall.finance.api.TransactionRequest;
import com.webmall.finance.api.TransactionView;
import com.webmall.finance.api.TransferRequest;
import com.webmall.finance.domain.FinTransaction;
import com.webmall.finance.service.TransactionQueryService;
import com.webmall.finance.service.TransactionService;
import com.webmall.shared.api.PageView;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** Money In, Money Out and transfers of the authenticated merchant. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/finance/transactions")
public class TransactionController {

    private final TransactionService transactions;
    private final TransactionQueryService queries;

    public TransactionController(TransactionService transactions, TransactionQueryService queries) {
        this.transactions = transactions;
        this.queries = queries;
    }

    @GetMapping
    public PageView<TransactionView> list(
            @RequestParam(required = false) Long accountId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) FinTransaction.TxnKind kind,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return queries.list(accountId, from, to, kind, search, page, size);
    }

    @GetMapping("/{id}")
    public TransactionView get(@PathVariable Long id) {
        return queries.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TransactionView record(@Valid @RequestBody TransactionRequest request) {
        return transactions.record(request);
    }

    @PostMapping("/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    public List<TransactionView> transfer(@Valid @RequestBody TransferRequest request) {
        return transactions.transfer(request);
    }

    @PostMapping("/{id}/reverse")
    public List<TransactionView> reverse(@PathVariable Long id, @Valid @RequestBody(required = false) ReverseRequest body) {
        return transactions.reverse(id, body == null ? null : body.reason());
    }
}
