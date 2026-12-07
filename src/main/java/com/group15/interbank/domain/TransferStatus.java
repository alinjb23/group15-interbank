package com.group15.interbank.domain;

/** Lifecycle: PENDING (debited, waiting for receiving bank) then COMPLETED or REJECTED (refunded). */
public enum TransferStatus {
    PENDING,
    COMPLETED,
    REJECTED
}
