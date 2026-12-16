package com.webmall.finance.service;

import com.webmall.finance.api.TransactionView;
import com.webmall.finance.domain.Expense;
import com.webmall.finance.domain.FinTransaction;
import com.webmall.finance.domain.FinancialAccount;
import com.webmall.finance.domain.PaymentAllocation;
import com.webmall.finance.domain.SupplierBill;
import com.webmall.finance.repository.ExpenseRepository;
import com.webmall.finance.repository.FinancialAccountRepository;
import com.webmall.finance.repository.PaymentAllocationRepository;
import com.webmall.finance.repository.SupplierBillRepository;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Turns transactions into response views, loading account names, allocations and their targets in bulk. */
@Component
public class TransactionViews {

    private final FinancialAccountRepository accounts;
    private final PaymentAllocationRepository allocations;
    private final SupplierBillRepository bills;
    private final ExpenseRepository expenses;

    public TransactionViews(FinancialAccountRepository accounts, PaymentAllocationRepository allocations,
                            SupplierBillRepository bills, ExpenseRepository expenses) {
        this.accounts = accounts;
        this.allocations = allocations;
        this.bills = bills;
        this.expenses = expenses;
    }

    public List<TransactionView> of(Long merchantId, List<FinTransaction> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        Map<Long, String> names = accounts.findByMerchantIdOrderByNameAsc(merchantId).stream()
                .collect(Collectors.toMap(FinancialAccount::getId, FinancialAccount::getName));
        List<Long> ids = list.stream().map(FinTransaction::getId).toList();
        List<PaymentAllocation> all = allocations.findByMerchantIdAndTransactionIdIn(merchantId, ids);
        Map<Long, List<PaymentAllocation>> byTransaction = all.stream()
                .collect(Collectors.groupingBy(PaymentAllocation::getTransactionId));
        Map<Long, String> references = references(merchantId, all);
        return list.stream().map(t -> view(t, names, byTransaction.getOrDefault(t.getId(), List.of()),
                references)).toList();
    }

    private Map<Long, String> references(Long merchantId, List<PaymentAllocation> all) {
        Set<Long> billIds = new HashSet<>();
        Set<Long> expenseIds = new HashSet<>();
        for (PaymentAllocation a : all) {
            (a.getTargetType() == PaymentAllocation.Target.BILL ? billIds : expenseIds).add(a.getTargetId());
        }
        Map<Long, String> found = new java.util.HashMap<>();
        // bill and expense ids come from different tables, so the keys are prefixed by type
        bills.findAllById(billIds).stream().filter(b -> b.getMerchantId().equals(merchantId))
                .forEach((SupplierBill b) -> found.put(key(PaymentAllocation.Target.BILL, b.getId()),
                        b.getReference()));
        expenses.findAllById(expenseIds).stream().filter(e -> e.getMerchantId().equals(merchantId))
                .forEach((Expense e) -> found.put(key(PaymentAllocation.Target.EXPENSE, e.getId()),
                        e.getReference()));
        return found;
    }

    private static Long key(PaymentAllocation.Target type, Long id) {
        return id * 10 + (type == PaymentAllocation.Target.BILL ? 1 : 2);
    }

    private static TransactionView view(FinTransaction t, Map<Long, String> names, List<PaymentAllocation> allocs,
                                        Map<Long, String> references) {
        List<TransactionView.AllocationView> parts = allocs.stream()
                .map(a -> new TransactionView.AllocationView(a.getTargetType(), a.getTargetId(),
                        references.get(key(a.getTargetType(), a.getTargetId())), a.getAmount()))
                .toList();
        return new TransactionView(t.getId(), t.getReference(), t.getDate(), t.getKind(), t.getReason(),
                t.getDirection(), t.getAccountId(), names.get(t.getAccountId()), t.getAmount(), t.getCurrency(),
                t.getCategory(), t.getDescription(), t.getPartyType(), t.getPartyId(), t.getPartyName(),
                t.getLocationId(), t.getTransferGroup(), t.getStatus(), t.getJournalEntryId(),
                t.getReconciliationId() != null, parts, t.getCreatedAt(), t.getCreatedBy());
    }
}
