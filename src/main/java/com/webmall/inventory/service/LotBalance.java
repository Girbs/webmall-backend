package com.webmall.inventory.service;

import com.webmall.inventory.domain.ReceptionLine;

import java.math.BigDecimal;

/** One posted lot with what is still on hand, calculated by {@link StockLedger}. */
public record LotBalance(ReceptionLine lot, BigDecimal orders, BigDecimal transferred, BigDecimal deficit) {

    public BigDecimal onHand() {
        return lot.getQuantityReceived().subtract(orders).subtract(transferred).subtract(deficit);
    }

    /** Legacy onHand is spendable stock. Reservations remain physically in the branch. */
    public BigDecimal physicalOnHand(BigDecimal reserved) {
        return onHand().add(reserved);
    }

    public boolean isEmpty() {
        return onHand().signum() <= 0;
    }

    /** Value of what is left at the lot's cost. */
    public BigDecimal value() {
        return onHand().multiply(lot.getUnitCost());
    }
}
