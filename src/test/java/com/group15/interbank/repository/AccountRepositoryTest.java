package com.group15.interbank.repository;

import com.group15.interbank.domain.Account;
import com.group15.interbank.domain.Bank;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PersistenceContext;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Data layer: mapping, constraints and optimistic locking against an embedded database. */
@DataJpaTest
class AccountRepositoryTest {

    @Autowired
    private BankRepository banks;

    @Autowired
    private AccountRepository accounts;

    @PersistenceContext
    private EntityManager em;

    private Bank bank;

    @BeforeEach
    void setUp() {
        bank = banks.save(new Bank("TESTBANK", "Test Bank", "TR"));
    }

    @Test
    void findsAccountByIbanTogetherWithItsBank() {
        accounts.save(new Account(bank, "TR990000000000000000000001", "Test Owner", new BigDecimal("100.00"), "TRY"));
        em.flush();
        em.clear();

        Account found = accounts.findByIban("TR990000000000000000000001").orElseThrow();

        assertThat(found.getOwnerName()).isEqualTo("Test Owner");
        assertThat(found.getBalance()).isEqualByComparingTo("100.00");
        assertThat(found.getBank().getCode()).isEqualTo("TESTBANK");
    }

    @Test
    void rejectsDuplicateIban() {
        accounts.saveAndFlush(new Account(bank, "TR990000000000000000000002", "First", BigDecimal.TEN, "TRY"));

        assertThatThrownBy(() -> accounts.saveAndFlush(
                new Account(bank, "TR990000000000000000000002", "Second", BigDecimal.ONE, "TRY")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsNegativeBalance() {
        assertThatThrownBy(() -> accounts.saveAndFlush(
                new Account(bank, "TR990000000000000000000003", "Owner", new BigDecimal("-1.00"), "TRY")))
                .isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    void optimisticLockingRejectsStaleUpdate() {
        Account saved = accounts.saveAndFlush(
                new Account(bank, "TR990000000000000000000004", "Owner", new BigDecimal("50.00"), "TRY"));
        em.clear();

        Account stale = em.find(Account.class, saved.getId());
        em.detach(stale);

        Account fresh = em.find(Account.class, saved.getId());
        fresh.credit(BigDecimal.ONE);
        em.flush(); // version 0 -> 1

        stale.debit(BigDecimal.ONE);
        assertThatThrownBy(() -> {
            em.merge(stale);
            em.flush();
        }).isInstanceOf(OptimisticLockException.class);
    }
}
