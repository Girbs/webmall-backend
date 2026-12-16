package com.webmall.finance.service;

import com.webmall.finance.api.AccountRequest;
import com.webmall.finance.api.AccountView;
import com.webmall.finance.api.LedgerGateway;
import com.webmall.finance.api.PostingCommand;
import com.webmall.finance.domain.AccountClass;
import com.webmall.finance.domain.FinancialAccount;
import com.webmall.finance.domain.LedgerAccount;
import com.webmall.finance.domain.SystemAccounts;
import com.webmall.finance.repository.FinancialAccountRepository;
import com.webmall.finance.repository.JournalEntryRepository;
import com.webmall.finance.repository.LedgerAccountRepository;
import com.webmall.location.api.LocationLookup;
import com.webmall.merchant.api.MerchantLookup;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.finance.Money;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

/**
 * The merchant's real-world money accounts. Every account owns an asset account of the chart, and its balance is
 * read from the books on every request, never stored. Owners see every account; managers only those of their own
 * locations. Accounts are kept in the business currency for now (foreign-currency accounts need exchange rates).
 */
@Service
public class FinancialAccountService {

    public static final String OPENING_SOURCE = "ACCOUNT_OPENING";

    private final FinancialAccountRepository accounts;
    private final LedgerAccountRepository ledgerAccounts;
    private final JournalEntryRepository entries;
    private final ChartService chart;
    private final LedgerGateway ledger;
    private final MerchantLookup merchants;
    private final LocationLookup locations;
    private final AccessPolicy accessPolicy;

    public FinancialAccountService(FinancialAccountRepository accounts, LedgerAccountRepository ledgerAccounts,
                                   JournalEntryRepository entries, ChartService chart, LedgerGateway ledger,
                                   MerchantLookup merchants, LocationLookup locations, AccessPolicy accessPolicy) {
        this.accounts = accounts;
        this.ledgerAccounts = ledgerAccounts;
        this.entries = entries;
        this.chart = chart;
        this.ledger = ledger;
        this.merchants = merchants;
        this.locations = locations;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<AccountView> list(boolean activeOnly) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.FINANCE_VIEW);
        return accounts.findByMerchantIdOrderByNameAsc(ctx.merchantId()).stream()
                .filter(a -> !activeOnly || a.isActive())
                .filter(a -> visibleTo(ctx, a))
                .map(a -> view(ctx.merchantId(), a))
                .toList();
    }

    @Transactional(readOnly = true)
    public AccountView get(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.FINANCE_VIEW);
        return view(ctx.merchantId(), requireVisible(ctx, id, false));
    }

    /** The account when the caller may use it; locks it for the posting that follows when asked. */
    @Transactional
    public FinancialAccount requireVisible(MerchantContext ctx, Long id, boolean lock) {
        FinancialAccount account = (lock ? accounts.findForUpdate(id, ctx.merchantId())
                : accounts.findByIdAndMerchantId(id, ctx.merchantId()))
                .orElseThrow(() -> new NotFoundException("Financial account", id));
        if (!visibleTo(ctx, account)) {
            throw new NotFoundException("Financial account", id);
        }
        return account;
    }

    /** Ids of the accounts the caller may see (owners: all). Never empty, so it can feed an SQL "in" list. */
    @Transactional(readOnly = true)
    public List<Long> visibleAccountIds(MerchantContext ctx) {
        List<Long> ids = accounts.findByMerchantIdOrderByNameAsc(ctx.merchantId()).stream()
                .filter(a -> visibleTo(ctx, a)).map(FinancialAccount::getId).toList();
        return ids.isEmpty() ? List.of(-1L) : ids;
    }

    /** What the books say the account holds, up to a date (null = now). */
    @Transactional(readOnly = true)
    public BigDecimal balanceOf(FinancialAccount account, LocalDate upTo) {
        return Money.round(entries.netDebit(account.getMerchantId(), account.getLedgerAccountId(), upTo));
    }

    @Transactional
    public AccountView create(AccountRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.FINANCE_MANAGE);
        Long merchantId = ctx.merchantId();
        String name = request.name().trim();
        if (accounts.existsByMerchantIdAndNameIgnoreCase(merchantId, name)) {
            throw new BusinessRuleException("A financial account named '" + name + "' already exists");
        }
        String currency = merchants.getView(merchantId).currency();
        if (request.currency() != null && !request.currency().equalsIgnoreCase(currency)) {
            throw new BusinessRuleException("Accounts are kept in " + currency
                    + ", the currency of the business. Foreign-currency accounts are not available yet");
        }
        checkLocation(merchantId, request.locationId());
        LocalDate openingDate = request.openingDate() == null ? LocalDate.now(ZoneOffset.UTC)
                : request.openingDate();
        if (openingDate.isAfter(LocalDate.now(ZoneOffset.UTC))) {
            throw new BusinessRuleException("The opening date cannot be in the future");
        }
        BigDecimal opening = Money.round(request.openingBalance());
        LedgerAccount asset = chart.create(merchantId, AccountClass.ASSET, name, null, 1000, 1199);
        FinancialAccount account = new FinancialAccount();
        account.setMerchantId(merchantId);
        account.setType(request.type());
        account.setCurrency(currency);
        account.setOpeningBalance(opening);
        account.setOpeningDate(openingDate);
        account.setLedgerAccountId(asset.getId());
        apply(account, request, name);
        FinancialAccount saved = accounts.saveAndFlush(account);
        if (opening.signum() > 0) {
            ledger.post(PostingCommand.of(merchantId, openingDate, "Opening balance of " + name, OPENING_SOURCE,
                            saved.getId(), "ACCOUNT-OPEN-" + saved.getId())
                    .tag(saved.getLocationId(), null)
                    .debitAccount(asset.getId(), opening)
                    .credit(SystemAccounts.OWNER_CAPITAL, opening)
                    .build());
        }
        return view(merchantId, saved);
    }

    /** Edits what does not change the money: name, institution, reference, location, description, active. */
    @Transactional
    public AccountView update(Long id, AccountRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.FINANCE_MANAGE);
        FinancialAccount account = requireVisible(ctx, id, true);
        if (request.version() != null && !request.version().equals(account.getVersion())) {
            throw new BusinessRuleException("This account was changed by someone else. Reload it and try again.");
        }
        String name = request.name().trim();
        if (!name.equalsIgnoreCase(account.getName())
                && accounts.existsByMerchantIdAndNameIgnoreCase(ctx.merchantId(), name)) {
            throw new BusinessRuleException("A financial account named '" + name + "' already exists");
        }
        if (request.type() != account.getType()) {
            throw new BusinessRuleException("The type of an account cannot change once it holds money");
        }
        checkLocation(ctx.merchantId(), request.locationId());
        if (Boolean.FALSE.equals(request.active()) && balanceOf(account, null).signum() != 0) {
            throw new BusinessRuleException("An account that still holds money cannot be deactivated. "
                    + "Transfer the balance out first");
        }
        apply(account, request, name);
        ledgerAccounts.findByIdAndMerchantId(account.getLedgerAccountId(), ctx.merchantId())
                .ifPresent(l -> l.setName(name));
        return view(ctx.merchantId(), accounts.saveAndFlush(account));
    }

    private void apply(FinancialAccount account, AccountRequest request, String name) {
        account.setName(name);
        account.setInstitution(blankToNull(request.institution()));
        account.setAccountRef(blankToNull(request.accountRef()));
        account.setLocationId(request.locationId());
        account.setDescription(blankToNull(request.description()));
        if (request.active() != null) {
            account.setActive(request.active());
        }
    }

    private void checkLocation(Long merchantId, Long locationId) {
        if (locationId != null && locations.find(merchantId, locationId).isEmpty()) {
            throw new BusinessRuleException("The location does not exist");
        }
    }

    /** Owners see every account; others only accounts of their locations (and the business-wide ones). */
    private static boolean visibleTo(MerchantContext ctx, FinancialAccount account) {
        return ctx.isOwner() || account.getLocationId() == null || ctx.canAccessLocation(account.getLocationId());
    }

    private AccountView view(Long merchantId, FinancialAccount a) {
        String code = ledgerAccounts.findByIdAndMerchantId(a.getLedgerAccountId(), merchantId)
                .map(LedgerAccount::getCode).orElse(null);
        return new AccountView(a.getId(), a.getName(), a.getType(), a.getInstitution(), a.getAccountRef(),
                a.getCurrency(), a.getOpeningBalance(), a.getOpeningDate(), a.getLocationId(), a.getDescription(),
                a.isActive(), balanceOf(a, null), a.getType().isImmediatelyAvailable(), code,
                a.getLastReconciledAt(), a.getCreatedAt(), a.getUpdatedAt(), a.getVersion());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
