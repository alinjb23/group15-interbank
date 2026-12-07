package com.group15.interbank.service.event;

import com.group15.interbank.domain.Transfer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Message exchanged between the banks over Kafka (serialized as JSON).
 * It is a self-contained snapshot, so consumers never need the sender's database session.
 */
public record TransferEvent(
        UUID eventId,
        EventType type,
        UUID transferId,
        String fromIban,
        String fromBankCode,
        String toIban,
        String toBankCode,
        BigDecimal amount,
        String currency,
        String status,
        String reason,
        Instant occurredAt) {

    public enum EventType {
        TRANSFER_INITIATED,
        TRANSFER_SETTLED
    }

    public static TransferEvent initiated(Transfer t) {
        return of(EventType.TRANSFER_INITIATED, t);
    }

    public static TransferEvent settled(Transfer t) {
        return of(EventType.TRANSFER_SETTLED, t);
    }

    private static TransferEvent of(EventType type, Transfer t) {
        return new TransferEvent(
                UUID.randomUUID(),
                type,
                t.getId(),
                t.getSourceAccount().getIban(),
                t.getSourceAccount().getBank().getCode(),
                t.getDestinationIban(),
                t.getDestinationBank().getCode(),
                t.getAmount(),
                t.getCurrency(),
                t.getStatus().name(),
                t.getFailureReason(),
                Instant.now());
    }
}
