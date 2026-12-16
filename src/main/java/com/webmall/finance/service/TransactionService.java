package com.webmall.finance.service;

import com.webmall.finance.api.AllocationRequest;
import com.webmall.finance.api.LedgerGateway;
import com.webmall.finance.api.PostingCommand;
import com.webmall.finance.api.TransactionRequest;
import com.webmall.finance.api.TransactionView;
import com.webmall.finance.api.TransferRequest;
import com.webmall.finance.domain.ExpenseCategory;
import com.webmall.finance.domain.FinTransaction;
import com.webmall.finance.domain.FinancialAccount;
import com.webmall.finance.domain.SystemAccounts;
import com.webmall.finance.domain.TxnReason;
import com.webmall.finance.repository.FinTransactionRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.finance.Money;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import com.webmall.shared.sequence.DocumentNumbers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Money In, Money Out, transfers and their reversal. Each movement locks its account, checks the funds, writes the
 * transaction and its balanced journal entry in one database transaction, so the cash screen and the books can
 * never disagree. A posted transaction is never edited: it is reversed.
 */
@Service
public class TransactionService {

    static final String PREFIX = "TXN";
    static final String TRANSFER_SOURCE = "TRANSFER";

    private final FinTransactionRepository txns;
    private final FinancialAccountService accounts;
    private final ExpenseCategoryService categories;
    private final SettlementService settlement;
    private final LedgerGateway ledger;
    private final TransactionViews views;
    private final DocumentNumbers numbers;
    private final AccessPolicy accessPolicy;

    public TransactionService(FinTransactionRepository txns, FinancialAccountService accounts,
                              ExpenseCategoryService categories, SettlementService settlement, LedgerGateway ledger,
                              TransactionViews views, DocumentNumbers numbers, AccessPolicy accessPolicy) {
        this.txns = txns;
        this.accounts = accounts;
        this.categories = categories;
        this.settlement = settlement;
        this.ledger = ledger;
        this.views = views;
        this.numbers = numbers;
        this.accessPolicy = accessPolicy;
    }

    /** Money In or Money Out on one account. A repeated idempotency key returns the first result. */
    @Transactional
    public TransactionView record(TransactionRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.FINANCE_RECORD);
        Long merchantId = ctx.merchantId();
        TxnReason reason = request.reason();
        if (!reason.isManual()) {
            throw new BusinessRuleException("Transfers are recorded from the transfer screen");
        }
        FinancialAccount account = usableAccount(ctx, request.accountId());
        Optional<FinTransaction> earlier = earlier(merchantId, request.idempotencyKey());
        if (earlier.isPresent()) {
            return views.of(merchantId, List.of(earlier.get())).get(0);
        }
        BigDecimal amount = Money.round(request.amount());
        LocalDate date = checkedDate(request.date(), account);
        ExpenseCategory category = categoryFor(merchantId, request);
        List<AllocationRequest> allocations = settlement.validate(reason, amount, request.allocations());
        if (!reason.isMoneyIn()) {
            requireFunds(account, amount);
        }
        FinTransaction t = leg(merchantId, account, date, FinTransaction.TxnKind.of(reason), reason, amount);
        t.setCategory(category == null ? null : category.getName());
        t.setDescription(blankToNull(request.description()));
        t.setPartyType(blankToNull(request.partyType()));
        t.setPartyId(request.partyId());
        t.setPartyName(blankToNull(request.partyName()));
        t.setIdempotencyKey(blankToNull(request.idempotencyKey()));
        FinTransaction saved = txns.saveAndFlush(t);
        PostingCommand.Builder entry = PostingCommand.of(merchantId, date, describe(saved), FinTransaction.SOURCE,
                saved.getId(), "TXN-" + saved.getId()).tag(account.getLocationId(), null);
        String counterKey = TransactionRules.counterKey(reason);
        boolean in = reason.isMoneyIn();
        if (in) {
            entry.debitAccount(account.getLedgerAccountId(), amount);
        } else {
            entry.creditAccount(account.getLedgerAccountId(), amount);
        }
        if (category != null) {
            counter(entry, in, null, category.getLedgerAccountId(), amount);
        } else {
            counter(entry, in, counterKey, null, amount);
        }
        saved.setJournalEntryId(ledger.post(entry.build()).entryId());
        txns.saveAndFlush(saved);
        settlement.apply(merchantId, saved.getId(), account.getCurrency(), allocations);
        return views.of(merchantId, List.of(saved)).get(0);
    }

    /** Moves money between two accounts (and charges the fee, if any, to the source) as one balanced entry. */
    @Transactional
    public List<TransactionView> transfer(TransferRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.FINANCE_RECORD);
        Long merchantId = ctx.merchantId();
        if (request.fromAccountId().equals(request.toAccountId())) {
            throw new BusinessRuleException("Choose two different accounts for a transfer");
        }
        Optional<FinTransaction> earlier = earlier(merchantId, request.idempotencyKey());
        if (earlier.isPresent()) {
            return views.of(merchantId, txns.findByMerchantIdAndTransferGroupOrderByIdAsc(merchantId,
                    earlier.get().getTransferGroup()));
        }
        // lock in id order so two opposite transfers can never wait on each other
        FinancialAccount from = null;
        FinancialAccount to = null;
        for (Long id : List.of(request.fromAccountId(), request.toAccountId()).stream().sorted().toList()) {
            FinancialAccount locked = usableAccount(ctx, id);
            if (id.equals(request.fromAccountId())) {
                from = locked;
            } else {
                to = locked;
            }
        }
        BigDecimal amount = Money.round(request.amount());
        BigDecimal fee = Money.round(request.fee());
        LocalDate date = checkedDate(request.date(), from);
        checkedDate(date, to);
        requireFunds(from, amount.add(fee));
        String group = UUID.randomUUID().toString();
        String note = blankToNull(request.description());
        FinTransaction out = transferLeg(merchantId, from, date, TxnReason.TRANSFER_OUT, amount, group, note);
        out.setIdempotencyKey(blankToNull(request.idempotencyKey()));
        out.setDescription(note == null ? "Transfer to " + to.getName() : note);
        FinTransaction in = transferLeg(merchantId, to, date, TxnReason.TRANSFER_IN, amount, group, note);
        in.setDescription(note == null ? "Transfer from " + from.getName() : note);
        List<FinTransaction> legs = new ArrayList<>(List.of(txns.saveAndFlush(out), txns.saveAndFlush(in)));
        if (fee.signum() > 0) {
            FinTransaction feeLeg = transferLeg(merchantId, from, date, TxnReason.TRANSFER_FEE, fee, group, note);
            feeLeg.setDescription("Transfer fee");
            legs.add(txns.saveAndFlush(feeLeg));
        }
        PostingCommand.Builder entry = PostingCommand.of(merchantId, date,
                        "Transfer " + from.getName() + " to " + to.getName(), TRANSFER_SOURCE, out.getId(),
                        "TRANSFER-" + group)
                .tag(to.getLocationId(), null).debitAccount(to.getLedgerAccountId(), amount)
                .tag(from.getLocationId(), null).creditAccount(from.getLedgerAccountId(), amount.add(fee))
                .debit(SystemAccounts.BANK_FEES, fee);
        Long entryId = ledger.post(entry.build()).entryId();
        for (FinTransaction leg : legs) {
            leg.setJournalEntryId(entryId);
            txns.saveAndFlush(leg);
        }
        return views.of(merchantId, legs);
    }

    /**
     * Cancels a posted transaction (a whole transfer when it is one leg of a transfer) with an opposite journal
     * entry, and gives back whatever it had settled. The original stays visible, marked as reversed.
     */
    @Transactional
    public List<TransactionView> reverse(Long id, String reason) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.FINANCE_MANAGE);
        Long merchantId = ctx.merchantId();
        FinTransaction first = txns.findForUpdate(id, merchantId)
                .orElseThrow(() -> new NotFoundException("Transaction", id));
        List<FinTransaction> group = first.getTransferGroup() == null ? List.of(first)
                : txns.findByMerchantIdAndTransferGroupOrderByIdAsc(merchantId, first.getTransferGroup());
        if (first.getStatus() == FinTransaction.TxnStatus.REVERSED) {
            throw new BusinessRuleException(first.getReference() + " was already reversed");
        }
        List<Long> accountIds = group.stream().map(FinTransaction::getAccountId).distinct().sorted().toList();
        for (Long accountId : accountIds) {
            accounts.requireVisible(ctx, accountId, true);
        }
        for (FinTransaction t : group) {
            if (t.getReconciliationId() != null) {
                throw new BusinessRuleException(t.getReference() + " is part of a completed reconciliation");
            }
            if (t.getDirection() == FinTransaction.Direction.IN) {
                requireFunds(accounts.requireVisible(ctx, t.getAccountId(), false), t.getAmount());
            }
        }
        if (ledger.reverse(merchantId, first.getJournalEntryId(), reason).alreadyPosted()) {
            throw new BusinessRuleException(first.getReference() + " was already reversed");
        }
        for (FinTransaction t : group) {
            settlement.revert(merchantId, t.getId());
            t.setStatus(FinTransaction.TxnStatus.REVERSED);
            txns.saveAndFlush(t);
        }
        return views.of(merchantId, group);
    }

    private FinancialAccount usableAccount(MerchantContext ctx, Long accountId) {
        FinancialAccount account = accounts.requireVisible(ctx, accountId, true);
        if (!account.isActive()) {
            throw new BusinessRuleException("The account '" + account.getName() + "' is not active");
        }
        return account;
    }

    private Optional<FinTransaction> earlier(Long merchantId, String idempotencyKey) {
        return idempotencyKey == null || idempotencyKey.isBlank() ? Optional.empty()
                : txns.findByMerchantIdAndIdempotencyKey(merchantId, idempotencyKey.trim());
    }

    /** Defaults to today; never in the future and never before the account existed. */
    private static LocalDate checkedDate(LocalDate requested, FinancialAccount account) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate date = requested == null ? today : requested;
        if (date.isAfter(today)) {
            throw new BusinessRuleException("The date cannot be in the future");
        }
        if (date.isBefore(account.getOpeningDate())) {
            throw new BusinessRuleException("The date is before the account '" + account.getName()
                    + "' was opened (" + account.getOpeningDate() + ")");
        }
        return date;
    }

    private void requireFunds(FinancialAccount account, BigDecimal amount) {
        BigDecimal balance = accounts.balanceOf(account, null);
        if (balance.compareTo(amount) < 0) {
            throw new BusinessRuleException("Not enough money in '" + account.getName() + "': balance " + balance
                    + ", needed " + amount);
        }
    }

    /** Operating expenses need a category; no other reason may carry one. */
    private ExpenseCategory categoryFor(Long merchantId, TransactionRequest request) {
        if (request.reason() == TxnReason.OPERATING_EXPENSE) {
            if (request.categoryId() == null) {
                throw new BusinessRuleException("Choose the expense category");
            }
            return categories.require(merchantId, request.categoryId());
        }
        if (request.categoryId() != null) {
            throw new BusinessRuleException("Only operating expenses have an expense category");
        }
        return null;
    }

    /** The opposite side of a Money In (credit) or Money Out (debit): by system key, or by an account id. */
    private static void counter(PostingCommand.Builder entry, boolean moneyIn, String key, Long accountId,
                                BigDecimal amount) {
        if (key != null) {
            if (moneyIn) {
                entry.credit(key, amount);
            } else {
                entry.debit(key, amount);
            }
        } else if (moneyIn) {
            entry.creditAccount(accountId, amount);
        } else {
            entry.debitAccount(accountId, amount);
        }
    }

    private FinTransaction leg(Long merchantId, FinancialAccount account, LocalDate date, FinTransaction.TxnKind kind,
                               TxnReason reason, BigDecimal amount) {
        FinTransaction t = new FinTransaction();
        t.setMerchantId(merchantId);
        t.setReference(numbers.next(merchantId, PREFIX));
        t.setDate(date);
        t.setKind(kind);
        t.setReason(reason);
        t.setDirection(reason.isMoneyIn() ? FinTransaction.Direction.IN : FinTransaction.Direction.OUT);
        t.setAccountId(account.getId());
        t.setAmount(amount);
        t.setCurrency(account.getCurrency());
        t.setExchangeRate(BigDecimal.ONE);
        t.setBaseAmount(amount);
        t.setLocationId(account.getLocationId());
        t.setSourceType(FinTransaction.SOURCE);
        return t;
    }

    private FinTransaction transferLeg(Long merchantId, FinancialAccount account, LocalDate date, TxnReason reason,
                                       BigDecimal amount, String group, String note) {
        FinTransaction t = leg(merchantId, account, date, FinTransaction.TxnKind.TRANSFER, reason, amount);
        t.setTransferGroup(group);
        t.setDescription(note);
        return t;
    }

    private static String describe(FinTransaction t) {
        String what = TransactionRules.label(t.getReason());
        String who = t.getPartyName() == null ? "" : " - " + t.getPartyName();
        return Character.toUpperCase(what.charAt(0)) + what.substring(1) + who + " (" + t.getReference() + ")";
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
