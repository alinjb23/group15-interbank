package com.group15.interbank.error;

/**
 * Business error codes returned in the SOAP Fault detail.
 * {@code clientError = true} maps to a SOAP Client fault (caller's mistake),
 * {@code false} maps to a Server fault (retry may succeed).
 */
public enum ErrorCode {
    ACCOUNT_NOT_FOUND(true),
    BANK_NOT_FOUND(true),
    TRANSACTION_NOT_FOUND(true),
    INSUFFICIENT_FUNDS(true),
    CURRENCY_MISMATCH(true),
    SAME_ACCOUNT(true),
    ACCOUNT_FROZEN(true),
    IDEMPOTENCY_CONFLICT(true),
    DUPLICATE_REQUEST(true),
    CONCURRENT_UPDATE(false),
    INTERNAL_ERROR(false);

    private final boolean clientError;

    ErrorCode(boolean clientError) {
        this.clientError = clientError;
    }

    public boolean isClientError() {
        return clientError;
    }
}
