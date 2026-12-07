package com.group15.interbank.config;

import com.group15.interbank.domain.Account;
import com.group15.interbank.domain.Bank;
import com.group15.interbank.repository.AccountRepository;
import com.group15.interbank.repository.BankRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/** Inserts two fictional demo banks and their accounts on first start (skipped if data exists). */
@Component
public class DataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final BankRepository banks;
    private final AccountRepository accounts;

    public DataSeeder(BankRepository banks, AccountRepository accounts) {
        this.banks = banks;
        this.accounts = accounts;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (banks.count() > 0) {
            return;
        }
        Bank a = banks.save(new Bank("G15ABANK", "Group 15 Bank A", "TR"));
        Bank b = banks.save(new Bank("G15BBANK", "Group 15 Bank B", "TR"));

        accounts.save(new Account(a, "TR150001000000000000000001", "Ali Kaya", money("25000.00"), "TRY"));
        accounts.save(new Account(a, "TR150001000000000000000002", "Elif Demir", money("8400.50"), "TRY"));
        accounts.save(new Account(a, "TR150001000000000000000003", "Deniz Aydin", money("3200.00"), "EUR"));

        accounts.save(new Account(b, "TR150002000000000000000001", "Mehmet Arslan", money("12000.00"), "TRY"));
        accounts.save(new Account(b, "TR150002000000000000000002", "Zeynep Celik", money("530.75"), "TRY"));
        Account frozen = new Account(b, "TR150002000000000000000003", "Can Ozturk", money("1000.00"), "TRY");
        frozen.freeze();
        accounts.save(frozen);

        log.info("Seeded 2 banks and 6 demo accounts");
    }

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }
}
