package com.webmall.shared.exception;

/** The caller is known but lacks the permission or location scope for the operation. Maps to HTTP 403. */
public class ForbiddenException extends WebmallException {

    public ForbiddenException(String message) {
        super(message);
    }
}
