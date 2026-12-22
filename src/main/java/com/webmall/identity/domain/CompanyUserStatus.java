package com.webmall.identity.domain;

/** Whether a membership may sign in and act. Deactivating keeps the history instead of deleting the row. */
public enum CompanyUserStatus {
    ACTIVE,
    INACTIVE
}
