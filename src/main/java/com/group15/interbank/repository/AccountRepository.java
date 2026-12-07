package com.group15.interbank.repository;

import com.group15.interbank.domain.Account;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    @EntityGraph(attributePaths = "bank")
    Optional<Account> findByIban(String iban);

    @EntityGraph(attributePaths = "bank")
    List<Account> findAllByOrderByBank_CodeAscOwnerNameAsc();

    @EntityGraph(attributePaths = "bank")
    List<Account> findByBank_CodeOrderByOwnerNameAsc(String bankCode);
}
