package com.group15.interbank.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** An interbank money transfer from a source account to an account at a (possibly different) bank. */
@Entity
@Table(name = "transfers", indexes = {
        @Index(name = "ix_transfers_status", columnList = "status"),
        @Index(name = "ix_transfers_created_at", columnList = "created_at")
})
public class Transfer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @NotBlank
    @Column(name = "idempotency_key", nullable = false, unique = true, length = 64)
    private String idempotencyKey;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_account_id", nullable = false)
    private Account sourceAccount;

    @NotBlank
    @Column(name = "destination_iban", nullable = false, length = 34)
    private String destinationIban;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "destination_bank_id", nullable = false)
    private Bank destinationBank;

    /** Set by the receiving bank once the destination account is resolved. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "destination_account_id")
    private Account destinationAccount;

    @NotNull
    @Positive
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @NotBlank
    @Column(nullable = false, length = 3)
    private String currency;

    @Column(length = 140)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TransferStatus status;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "settled_at")
    private Instant settledAt;

    @Version
    private long version;

    @OneToMany(mappedBy = "transfer")
    @OrderBy("id ASC")
    private List<AuditLog> auditTrail = new ArrayList<>();

    protected Transfer() {
        // required by JPA
    }

    public static Transfer initiate(String idempotencyKey, Account source, String destinationIban,
                                    Bank destinationBank, BigDecimal amount, String currency,
                                    String description) {
        Transfer t = new Transfer();
        t.idempotencyKey = idempotencyKey;
        t.sourceAccount = source;
        t.destinationIban = destinationIban;
        t.destinationBank = destinationBank;
        t.amount = amount;
        t.currency = currency;
        t.description = description;
        t.status = TransferStatus.PENDING;
        t.createdAt = Instant.now();
        return t;
    }

    public void complete(Account destination) {
        this.destinationAccount = destination;
        this.status = TransferStatus.COMPLETED;
        this.settledAt = Instant.now();
    }

    public void reject(String reason) {
        this.status = TransferStatus.REJECTED;
        this.failureReason = reason;
        this.settledAt = Instant.now();
    }

    public boolean isPending() {
        return status == TransferStatus.PENDING;
    }

    /** True when a replayed request carries the same business payload as this transfer. */
    public boolean sameRequestAs(String fromIban, String toIban, String toBankCode,
                                 BigDecimal otherAmount, String otherCurrency) {
        return sourceAccount.getIban().equals(fromIban)
                && destinationIban.equals(toIban)
                && destinationBank.getCode().equals(toBankCode)
                && amount.compareTo(otherAmount) == 0
                && currency.equals(otherCurrency);
    }

    public UUID getId() {
        return id;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Account getSourceAccount() {
        return sourceAccount;
    }

    public String getDestinationIban() {
        return destinationIban;
    }

    public Bank getDestinationBank() {
        return destinationBank;
    }

    public Account getDestinationAccount() {
        return destinationAccount;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getDescription() {
        return description;
    }

    public TransferStatus getStatus() {
        return status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getSettledAt() {
        return settledAt;
    }

    public List<AuditLog> getAuditTrail() {
        return auditTrail;
    }
}
