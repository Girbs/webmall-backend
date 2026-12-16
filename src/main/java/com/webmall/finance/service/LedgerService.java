package com.webmall.finance.service;

import com.webmall.finance.api.LedgerGateway;
import com.webmall.finance.api.PostedEntry;
import com.webmall.finance.api.PostingCommand;
import com.webmall.finance.domain.EntryStatus;
import com.webmall.finance.domain.JournalEntry;
import com.webmall.finance.domain.JournalLine;
import com.webmall.finance.repository.AccountingPeriodRepository;
import com.webmall.finance.repository.JournalEntryRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.finance.Money;
import com.webmall.shared.security.MerchantContextHolder;
import com.webmall.shared.sequence.DocumentNumbers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;

/**
 * The only writer of journal entries. Every entry is balanced (debits equal credits to the cent), dated in an open
 * period, numbered, and unique per source key, so one business event can never reach the books twice. Entries are
 * immutable once written; a correction is a reversal. Callers must already be in a transaction, so the business
 * record and its entry succeed or fail together.
 */
@Service
public class LedgerService implements LedgerGateway {

    static final String PREFIX = "JE";

    private final JournalEntryRepository entries;
    private final AccountingPeriodRepository periods;
    private final ChartService chart;
    private final DocumentNumbers numbers;

    public LedgerService(JournalEntryRepository entries, AccountingPeriodRepository periods, ChartService chart,
                         DocumentNumbers numbers) {
        this.entries = entries;
        this.periods = periods;
        this.chart = chart;
        this.numbers = numbers;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PostedEntry post(PostingCommand command) {
        Optional<JournalEntry> earlier = entries.findByMerchantIdAndSourceKey(command.merchantId(),
                command.sourceKey());
        if (earlier.isPresent()) {
            return new PostedEntry(earlier.get().getId(), earlier.get().getReference(), true);
        }
        if (command.legs().size() < 2) {
            throw new BusinessRuleException("A journal entry needs at least two lines");
        }
        requireOpenPeriod(command.merchantId(), command.date());
        JournalEntry entry = new JournalEntry(command.merchantId(), numbers.next(command.merchantId(), PREFIX),
                command.date(), command.description(), command.sourceType(), command.sourceId(),
                command.sourceKey(), currentUser());
        for (PostingCommand.Leg leg : command.legs()) {
            BigDecimal debit = Money.round(leg.debit());
            BigDecimal credit = Money.round(leg.credit());
            if (debit.signum() < 0 || credit.signum() < 0 || (debit.signum() > 0 && credit.signum() > 0)) {
                throw new BusinessRuleException("A journal line is either a debit or a credit, never negative");
            }
            Long accountId = leg.accountId() != null ? chart.requireOwned(command.merchantId(), leg.accountId())
                    : chart.idOf(command.merchantId(), leg.accountKey());
            JournalLine line = new JournalLine(command.merchantId(), accountId, debit, credit);
            line.setLocationId(leg.locationId());
            line.setChannel(leg.channel());
            line.setMemo(leg.memo());
            entry.addLine(line);
        }
        if (entry.totalDebit().compareTo(entry.totalCredit()) != 0) {
            throw new BusinessRuleException("The journal entry does not balance: debits " + entry.totalDebit()
                    + ", credits " + entry.totalCredit());
        }
        JournalEntry saved = entries.saveAndFlush(entry);
        return new PostedEntry(saved.getId(), saved.getReference(), false);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PostedEntry reverse(Long merchantId, Long entryId, String reason) {
        JournalEntry original = entries.findForUpdate(entryId, merchantId)
                .orElseThrow(() -> new NotFoundException("Journal entry", entryId));
        if (original.getStatus() == EntryStatus.REVERSED) {
            JournalEntry done = entries.findByIdAndMerchantId(original.getReversedByEntryId(), merchantId)
                    .orElseThrow();
            return new PostedEntry(done.getId(), done.getReference(), true);
        }
        if (original.getReversesEntryId() != null) {
            throw new BusinessRuleException("A reversing entry cannot itself be reversed; post a new entry");
        }
        LocalDate date = periods.isClosedOn(merchantId, original.getEntryDate())
                ? LocalDate.now(ZoneOffset.UTC) : original.getEntryDate();
        requireOpenPeriod(merchantId, date);
        String why = reason == null || reason.isBlank() ? null : reason.trim();
        JournalEntry reversal = new JournalEntry(merchantId, numbers.next(merchantId, PREFIX), date,
                "Reversal of " + original.getReference() + (why == null ? "" : ": " + why),
                original.getSourceType(), original.getSourceId(), "REV-" + original.getSourceKey(), currentUser());
        reversal.setReversesEntryId(original.getId());
        for (JournalLine line : original.getLines()) {
            JournalLine opposite = new JournalLine(merchantId, line.getLedgerAccountId(), line.getCredit(),
                    line.getDebit());
            opposite.setLocationId(line.getLocationId());
            opposite.setChannel(line.getChannel());
            opposite.setMemo(line.getMemo());
            reversal.addLine(opposite);
        }
        JournalEntry saved = entries.saveAndFlush(reversal);
        original.setStatus(EntryStatus.REVERSED);
        original.setReversedByEntryId(saved.getId());
        original.setReversalReason(why);
        entries.saveAndFlush(original);
        return new PostedEntry(saved.getId(), saved.getReference(), false);
    }

    private static String currentUser() {
        return MerchantContextHolder.current().map(c -> c.email()).orElse("system");
    }

    private void requireOpenPeriod(Long merchantId, LocalDate date) {
        if (periods.isClosedOn(merchantId, date)) {
            throw new BusinessRuleException("The accounting period containing " + date
                    + " is closed. Reopen it or choose another date");
        }
    }
}
