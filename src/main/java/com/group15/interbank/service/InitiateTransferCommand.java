package com.group15.interbank.service;

import java.math.BigDecimal;

/** Input for {@link TransferService#initiate}; already schema-validated by the SOAP layer. */
public record InitiateTransferCommand(
        String idempotencyKey,
        String fromIban,
        String toIban,
        String toBankCode,
        BigDecimal amount,
        String currency,
        String description) {
}
