package com.webmall.shared.exception;

/** Base type for business-rule and access failures; each subclass maps to one HTTP status. */
public abstract class WebmallException extends RuntimeException {

    protected WebmallException(String message) {
        super(message);
    }
}
