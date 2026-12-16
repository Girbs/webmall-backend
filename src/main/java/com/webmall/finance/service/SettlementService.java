package com.webmall.finance.service;

import com.webmall.finance.api.AllocationRequest;
import com.webmall.finance.domain.Expense;
import com.webmall.finance.domain.PaymentAllocation;
import com.webmall.finance.domain.SupplierBill;
import com.webmall.finance.domain.TxnReason;
import com.webmall.finance.repository.ExpenseRepository;
import com.webmall.finance.repository.PaymentAllocationRepository;
import com.webmall.finance.repository.SupplierBillRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.finance.Money;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Applies a payment to what it settles: supplier bills and expenses. The target row is locked while its paid amount
 * changes, so two payments can never settle more than is owed, and reversing a payment gives the amount back.
 */
@Service
public class SettlementService {

    private final SupplierBillRepository bills;
    private final ExpenseRepository expenses;
    private final PaymentAllocationRepository allocations;

    public SettlementService(SupplierBillRepository bills, ExpenseRepository expenses,
                             PaymentAllocationRepository allocations) {
        this.bills = bills;
        this.expenses = expenses;
        this.allocations = allocations;
    }

    /** Shape checks that need no database: which targets a reason may settle, and that the amounts add up. */
    List<AllocationRequest> validate(TxnReason reason, BigDecimal amount, List<AllocationRequest> requested) {
        List<AllocationRequest> list = requested == null ? List.of() : requested;
        PaymentAllocation.Target expected = switch (reason) {
            case SUPPLIER_PAYMENT -> PaymentAllocation.Target.BILL;
            case EXPENSE_PAYMENT -> PaymentAllocation.Target.EXPENSE;
            default -> null;
        };
        if (expected == null) {
            if (!list.isEmpty()) {
                throw new BusinessRuleException("Only supplier and expense payments can settle bills or expenses");
            }
            return list;
        }
        if (list.isEmpty() && reason == TxnReason.EXPENSE_PAYMENT) {
            throw new BusinessRuleException("Choose the expense this payment settles");
        }
        Set<Long> seen = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        for (AllocationRequest a : list) {
            if (a.targetType() != expected) {
                throw new BusinessRuleException("A " + TransactionRules.label(reason) + " can only settle "
                        + expected.name().toLowerCase() + "s");
            }
            if (!seen.add(a.targetId())) {
                throw new BusinessRuleException("The same " + expected.name().toLowerCase() + " is listed twice");
            }
            total = total.add(Money.round(a.amount()));
        }
        if (total.compareTo(amount) > 0) {
            throw new BusinessRuleException("The amounts settled (" + total + ") exceed the payment (" + amount + ")");
        }
        if (reason == TxnReason.EXPENSE_PAYMENT && total.compareTo(amount) != 0) {
            throw new BusinessRuleException("An expense payment must settle exactly its amount");
        }
        return list;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void apply(Long merchantId, Long transactionId, String currency, List<AllocationRequest> list) {
        for (AllocationRequest a : list) {
            BigDecimal amount = Money.round(a.amount());
            if (a.targetType() == PaymentAllocation.Target.BILL) {
                SupplierBill bill = bills.findForUpdate(a.targetId(), merchantId)
                        .orElseThrow(() -> new NotFoundException("Supplier bill", a.targetId()));
                requireSettleable(bill.getReference(), bill.getStatus() == SupplierBill.BillStatus.VOID,
                        bill.getCurrency(), currency, bill.outstanding(), amount);
                bill.setPaidAmount(bill.getPaidAmount().add(amount));
                bill.setStatus(billStatus(bill));
                bills.saveAndFlush(bill);
            } else if (a.targetType() == PaymentAllocation.Target.EXPENSE) {
                Expense expense = expenses.findForUpdate(a.targetId(), merchantId)
                        .orElseThrow(() -> new NotFoundException("Expense", a.targetId()));
                requireSettleable(expense.getReference(), expense.getStatus() == Expense.ExpenseStatus.VOID,
                        expense.getCurrency(), currency, expense.outstanding(), amount);
                expense.setPaidAmount(expense.getPaidAmount().add(amount));
                expense.setStatus(expenseStatus(expense));
                expenses.saveAndFlush(expense);
            } else {
                throw new BusinessRuleException("Orders are settled from the order itself");
            }
            allocations.save(new PaymentAllocation(merchantId, transactionId, a.targetType(), a.targetId(), amount));
        }
        allocations.flush();
    }

    /** Gives the settled amounts back when the payment is reversed. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void revert(Long merchantId, Long transactionId) {
        for (PaymentAllocation a : allocations.findByMerchantIdAndTransactionId(merchantId, transactionId)) {
            if (a.getTargetType() == PaymentAllocation.Target.BILL) {
                bills.findForUpdate(a.getTargetId(), merchantId).ifPresent(bill -> {
                    bill.setPaidAmount(bill.getPaidAmount().subtract(a.getAmount()).max(BigDecimal.ZERO));
                    if (bill.getStatus() != SupplierBill.BillStatus.VOID) {
                        bill.setStatus(billStatus(bill));
                    }
                    bills.saveAndFlush(bill);
                });
            } else if (a.getTargetType() == PaymentAllocation.Target.EXPENSE) {
                expenses.findForUpdate(a.getTargetId(), merchantId).ifPresent(expense -> {
                    expense.setPaidAmount(expense.getPaidAmount().subtract(a.getAmount()).max(BigDecimal.ZERO));
                    if (expense.getStatus() != Expense.ExpenseStatus.VOID) {
                        expense.setStatus(expenseStatus(expense));
                    }
                    expenses.saveAndFlush(expense);
                });
            }
        }
    }

    private static void requireSettleable(String reference, boolean voided, String targetCurrency,
                                          String paymentCurrency, BigDecimal outstanding, BigDecimal amount) {
        if (voided) {
            throw new BusinessRuleException(reference + " is void and cannot be paid");
        }
        if (!targetCurrency.equals(paymentCurrency)) {
            throw new BusinessRuleException(reference + " is in " + targetCurrency + ", the payment is in "
                    + paymentCurrency);
        }
        if (amount.compareTo(outstanding) > 0) {
            throw new BusinessRuleException("The payment of " + amount + " exceeds the " + outstanding
                    + " still owed on " + reference);
        }
    }

    static SupplierBill.BillStatus billStatus(SupplierBill bill) {
        if (bill.getPaidAmount().signum() == 0) {
            return SupplierBill.BillStatus.OPEN;
        }
        return bill.getPaidAmount().compareTo(bill.getTotal()) >= 0 ? SupplierBill.BillStatus.PAID
                : SupplierBill.BillStatus.PARTIAL;
    }

    static Expense.ExpenseStatus expenseStatus(Expense expense) {
        if (expense.getPaidAmount().signum() == 0) {
            return Expense.ExpenseStatus.UNPAID;
        }
        return expense.getPaidAmount().compareTo(expense.total()) >= 0 ? Expense.ExpenseStatus.PAID
                : Expense.ExpenseStatus.PARTIAL;
    }
}
