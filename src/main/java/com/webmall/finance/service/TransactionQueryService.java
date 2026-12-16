package com.webmall.finance.service;

import com.webmall.finance.api.TransactionView;
import com.webmall.finance.domain.FinTransaction;
import com.webmall.finance.repository.FinTransactionRepository;
import com.webmall.shared.api.PageView;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/** Reads of the money movements: the transactions list and one transaction. Managers see their own accounts only. */
@Service
public class TransactionQueryService {

    private final FinTransactionRepository txns;
    private final FinancialAccountService accounts;
    private final TransactionViews views;
    private final AccessPolicy accessPolicy;

    public TransactionQueryService(FinTransactionRepository txns, FinancialAccountService accounts,
                                   TransactionViews views, AccessPolicy accessPolicy) {
        this.txns = txns;
        this.accounts = accounts;
        this.views = views;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public PageView<TransactionView> list(Long accountId, LocalDate from, LocalDate to,
                                          FinTransaction.TxnKind kind, String search, int page, int size) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.FINANCE_VIEW);
        if (accountId != null) {
            accounts.requireVisible(ctx, accountId, false);
        }
        int safeSize = Math.min(Math.max(size, 1), 100);
        String pattern = "%" + (search == null ? "" : search.trim().toLowerCase(Locale.ROOT)) + "%";
        Page<FinTransaction> found = txns.search(ctx.merchantId(), accountId, !ctx.isOwner(),
                accounts.visibleAccountIds(ctx), from, to, kind, pattern,
                PageRequest.of(Math.max(page, 0), safeSize));
        return new PageView<>(views.of(ctx.merchantId(), found.getContent()), found.getNumber(), found.getSize(),
                found.getTotalElements(), found.getTotalPages());
    }

    @Transactional(readOnly = true)
    public TransactionView get(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.FINANCE_VIEW);
        FinTransaction t = txns.findByIdAndMerchantId(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("Transaction", id));
        accounts.requireVisible(ctx, t.getAccountId(), false);
        return views.of(ctx.merchantId(), List.of(t)).get(0);
    }
}
