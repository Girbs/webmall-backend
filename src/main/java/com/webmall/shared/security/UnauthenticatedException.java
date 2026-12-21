package com.webmall.shared.security;

import com.webmall.shared.exception.WebmallException;

/** No merchant context could be established for the request. Maps to HTTP 401. */
public class UnauthenticatedException extends WebmallException {

    public UnauthenticatedException() {
        super("Authentication is required");
    }

    public UnauthenticatedException(String message) {
        super(message);
    }
}
