package com.webmall.shared.exception;

/** A business rule rejected the operation (duplicate code, invalid state transition, ...). Maps to HTTP 409. */
public class BusinessRuleException extends WebmallException {

    public BusinessRuleException(String message) {
        super(message);
    }
}
