package com.group15.interbank.domain;

import com.group15.interbank.error.ErrorCode;
import com.group15.interbank.error.InterbankException;
import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;

/**
 * A customer account held at a {@link Bank}.
 * <p>
 * Integrity is protected three ways: bean validation (balance &gt;= 0), a database
 * CHECK constraint, and optimistic locking via {@link Version} so two concurrent
 * transfers can never both spend the same money.
 */
@Entity
@Table(name = "accounts",
        check = @CheckConstraint(name = "ck_accounts_balance_non_negative", constraint = "balance >= 0"))
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank
    @Pattern(regexp = "[A-Z]{2}[0-9]{2}[A-Z0-9]{10,30}")
    @Column(nullable = false, unique = true, length = 34)
    private String iban;

    @NotBlank
    @Column(name = "owner_name", nullable = false, length = 100)
    private String ownerName;

    @NotNull
    @DecimalMin("0.00")
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @NotBlank
    @Pattern(regexp = "[A-Z]{3}")
    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AccountStatus status = AccountStatus.ACTIVE;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bank_id", nullable = false)
    private Bank bank;

    @Version
    private long version;

    protected Account() {
        // required by JPA
    }

    public Account(Bank bank, String iban, String ownerName, BigDecimal balance, String currency) {
        this.bank = bank;
        this.iban = iban;
        this.ownerName = ownerName;
        this.balance = balance;
        this.currency = currency;
    }

    public void debit(BigDecimal amount) {
        if (balance.compareTo(amount) < 0) {
            throw new InterbankException(ErrorCode.INSUFFICIENT_FUNDS,
                    "Account " + iban + " has insufficient funds");
        }
        balance = balance.subtract(amount);
    }

    public void credit(BigDecimal amount) {
        balance = balance.add(amount);
    }

    public boolean isActive() {
        return status == AccountStatus.ACTIVE;
    }

    public void freeze() {
        status = AccountStatus.FROZEN;
    }

    public Long getId() {
        return id;
    }

    public String getIban() {
        return iban;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public String getCurrency() {
        return currency;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public Bank getBank() {
        return bank;
    }

    public long getVersion() {
        return version;
    }
}
