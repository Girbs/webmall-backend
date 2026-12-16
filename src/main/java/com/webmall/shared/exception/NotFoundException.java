package com.webmall.shared.exception;

/** The requested resource does not exist, or belongs to another merchant (deliberately indistinguishable). */
public class NotFoundException extends WebmallException {

    public NotFoundException(String resource, Object id) {
        super(resource + " " + id + " was not found");
    }
}
