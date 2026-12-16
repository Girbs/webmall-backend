package com.webmall.finance.service;

import com.webmall.finance.domain.AccountClass;
import com.webmall.finance.domain.LedgerAccount;
import com.webmall.finance.domain.SystemAccounts;
import com.webmall.finance.repository.LedgerAccountRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * The chart of accounts of a merchant. The default chart is created once (at onboarding, or on first use for
 * merchants that existed before the finance module) and accounts are always found by their system key, so renaming
 * an account never breaks a posting rule.
 */
@Service
public class ChartService {

    private final LedgerAccountRepository accounts;

    public ChartService(LedgerAccountRepository accounts) {
        this.accounts = accounts;
    }

    /** Creates the default accounts when the merchant has none. Safe to call any number of times. */
    @Transactional
    public void ensureChart(Long merchantId) {
        if (accounts.existsByMerchantId(merchantId)) {
            return;
        }
        for (SystemAccounts.Template t : SystemAccounts.defaults()) {
            accounts.save(new LedgerAccount(merchantId, t.code(), t.name(), t.classification(), t.key()));
        }
        accounts.flush();
    }

    /** The id of the account that plays this role. Creates the default chart first when it is missing. */
    @Transactional
    public Long idOf(Long merchantId, String systemKey) {
        return accounts.findByMerchantIdAndSystemKey(merchantId, systemKey)
                .or(() -> {
                    ensureChart(merchantId);
                    return accounts.findByMerchantIdAndSystemKey(merchantId, systemKey);
                })
                .orElseThrow(() -> new BusinessRuleException("The chart of accounts has no account for " + systemKey))
                .getId();
    }

    /** Confirms that the account belongs to the merchant (a posting may never touch another tenant's account). */
    @Transactional(readOnly = true)
    public Long requireOwned(Long merchantId, Long ledgerAccountId) {
        return accounts.findByIdAndMerchantId(ledgerAccountId, merchantId)
                .orElseThrow(() -> new NotFoundException("Ledger account", ledgerAccountId))
                .getId();
    }

    /** Adds an account to the chart with the next free code of the range. */
    @Transactional
    public LedgerAccount create(Long merchantId, AccountClass classification, String name, String systemKey,
                                int rangeStart, int rangeEnd) {
        ensureChart(merchantId);
        for (int code = rangeStart; code <= rangeEnd; code++) {
            String text = String.valueOf(code);
            if (!accounts.existsByMerchantIdAndCode(merchantId, text)) {
                return accounts.saveAndFlush(new LedgerAccount(merchantId, text, name, classification, systemKey));
            }
        }
        throw new BusinessRuleException("No free account code left between " + rangeStart + " and " + rangeEnd);
    }

    /** A manual account: the code must be free and start with the digit of its class. */
    @Transactional
    public LedgerAccount createManual(Long merchantId, String code, String name, AccountClass classification) {
        ensureChart(merchantId);
        String clean = code == null ? "" : code.trim();
        if (!clean.matches("\\d{4}") || clean.charAt(0) != classification.codePrefix()) {
            throw new BusinessRuleException("Account codes have 4 digits and start with "
                    + classification.codePrefix() + " for " + classification.name().toLowerCase());
        }
        if (accounts.existsByMerchantIdAndCode(merchantId, clean)) {
            throw new BusinessRuleException("The account code " + clean + " is already used");
        }
        return accounts.saveAndFlush(new LedgerAccount(merchantId, clean, name.trim(), classification, null));
    }

    @Transactional
    public List<LedgerAccount> list(Long merchantId) {
        ensureChart(merchantId);
        return accounts.findByMerchantIdOrderByCodeAsc(merchantId);
    }
}
