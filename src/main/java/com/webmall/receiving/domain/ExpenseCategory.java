package com.webmall.receiving.domain;

/** Costs that make the real price of goods higher than the supplier's invoice (they are spread over the lines). */
public enum ExpenseCategory {
    TRANSPORT, CUSTOMS, IMPORT_FEES, HANDLING, INSURANCE,
    /** Tax that cannot be recovered later (recoverable tax is not a cost and must not be entered). */
    NON_RECOVERABLE_TAX,
    OTHER
}
