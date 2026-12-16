package com.webmall.finance.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * One business event to write into the books. {@code sourceKey} must be unique per merchant and identify the event
 * ("ORDER-SALE-17"): posting the same key again returns the first entry instead of booking it twice.
 * Each leg names a ledger account by its system key and carries either a debit or a credit.
 */
public record PostingCommand(Long merchantId, LocalDate date, String description, String sourceType, Long sourceId,
                             String sourceKey, List<Leg> legs) {

    /** The account is named by its system key, or directly by id (accounts of the merchant's own, such as a bank). */
    public record Leg(String accountKey, Long accountId, BigDecimal debit, BigDecimal credit, Long locationId,
                      String channel, String memo) {
    }

    public static Builder of(Long merchantId, LocalDate date, String description, String sourceType, Long sourceId,
                             String sourceKey) {
        return new Builder(merchantId, date, description, sourceType, sourceId, sourceKey);
    }

    /** Small helper so posting rules read like accounting: {@code .debit(KEY, amount).credit(KEY, amount)}. */
    public static final class Builder {
        private final Long merchantId;
        private final LocalDate date;
        private final String description;
        private final String sourceType;
        private final Long sourceId;
        private final String sourceKey;
        private final List<Leg> legs = new ArrayList<>();
        private Long locationId;
        private String channel;

        private Builder(Long merchantId, LocalDate date, String description, String sourceType, Long sourceId,
                        String sourceKey) {
            this.merchantId = merchantId;
            this.date = date;
            this.description = description;
            this.sourceType = sourceType;
            this.sourceId = sourceId;
            this.sourceKey = sourceKey;
        }

        /** Location and channel written on every following leg (for profitability by location / channel). */
        public Builder tag(Long locationId, String channel) {
            this.locationId = locationId;
            this.channel = channel;
            return this;
        }

        public Builder debit(String accountKey, BigDecimal amount) {
            return add(accountKey, null, amount, BigDecimal.ZERO);
        }

        public Builder credit(String accountKey, BigDecimal amount) {
            return add(accountKey, null, BigDecimal.ZERO, amount);
        }

        public Builder debitAccount(Long accountId, BigDecimal amount) {
            return add(null, accountId, amount, BigDecimal.ZERO);
        }

        public Builder creditAccount(Long accountId, BigDecimal amount) {
            return add(null, accountId, BigDecimal.ZERO, amount);
        }

        private Builder add(String accountKey, Long accountId, BigDecimal debit, BigDecimal credit) {
            if (debit.signum() != 0 || credit.signum() != 0) {
                legs.add(new Leg(accountKey, accountId, debit, credit, locationId, channel, null));
            }
            return this;
        }

        public PostingCommand build() {
            return new PostingCommand(merchantId, date, description, sourceType, sourceId, sourceKey,
                    List.copyOf(legs));
        }
    }
}
