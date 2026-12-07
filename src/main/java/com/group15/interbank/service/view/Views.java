package com.group15.interbank.service.view;

import com.group15.interbank.domain.Account;
import com.group15.interbank.domain.AuditLog;
import com.group15.interbank.domain.Bank;
import com.group15.interbank.domain.Transfer;
import com.group15.interbank.domain.TransferStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Immutable read models built inside a transaction, so the API layer never touches
 * lazy-loaded JPA entities.
 */
public final class Views {

    private Views() {
    }

    public record BankView(String code, String name, String country) {
        public static BankView of(Bank b) {
            return new BankView(b.getCode(), b.getName(), b.getCountry());
        }
    }

    public record AccountView(String iban, String ownerName, String bankCode, String bankName,
                              BigDecimal balance, String currency, String status) {
        public static AccountView of(Account a) {
            return new AccountView(a.getIban(), a.getOwnerName(), a.getBank().getCode(), a.getBank().getName(),
                    a.getBalance(), a.getCurrency(), a.getStatus().name());
        }
    }

    public record TransferView(UUID transactionId, String idempotencyKey, String fromIban, String fromBankCode,
                               String toIban, String toBankCode, BigDecimal amount, String currency,
                               String description, TransferStatus status, String failureReason,
                               Instant createdAt, Instant settledAt) {
        public static TransferView of(Transfer t) {
            return new TransferView(t.getId(), t.getIdempotencyKey(), t.getSourceAccount().getIban(),
                    t.getSourceAccount().getBank().getCode(), t.getDestinationIban(),
                    t.getDestinationBank().getCode(), t.getAmount(), t.getCurrency(), t.getDescription(),
                    t.getStatus(), t.getFailureReason(), t.getCreatedAt(), t.getSettledAt());
        }
    }

    public record AuditView(UUID transactionId, String eventType, String topic, int partition, long offset,
                            String payload, Instant recordedAt) {
        public static AuditView of(AuditLog a) {
            return new AuditView(a.getTransfer().getId(), a.getEventType(), a.getTopic(), a.getPartition(),
                    a.getOffset(), a.getPayload(), a.getRecordedAt());
        }
    }

    /** Result of InitiateTransfer; {@code replayed} is true when the idempotency key was already used. */
    public record InitiateResult(TransferView transfer, boolean replayed) {
    }

    public record Verification(TransferView transfer, boolean verified, String message, List<AuditView> events) {
    }
}
