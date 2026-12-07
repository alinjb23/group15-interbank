package com.group15.interbank.service;

import com.group15.interbank.domain.Transfer;
import com.group15.interbank.domain.TransferStatus;
import com.group15.interbank.error.ErrorCode;
import com.group15.interbank.error.InterbankException;
import com.group15.interbank.repository.AccountRepository;
import com.group15.interbank.repository.AuditLogRepository;
import com.group15.interbank.repository.BankRepository;
import com.group15.interbank.repository.TransferRepository;
import com.group15.interbank.service.event.TransferEvent.EventType;
import com.group15.interbank.service.view.Views.AccountView;
import com.group15.interbank.service.view.Views.AuditView;
import com.group15.interbank.service.view.Views.BankView;
import com.group15.interbank.service.view.Views.TransferView;
import com.group15.interbank.service.view.Views.Verification;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Read side: every method runs in a read-only transaction and returns immutable views. */
@Service
@Transactional(readOnly = true)
public class QueryService {

    public static final int DEFAULT_LIMIT = 20;

    private final BankRepository banks;
    private final AccountRepository accounts;
    private final TransferRepository transfers;
    private final AuditLogRepository auditLogs;

    public QueryService(BankRepository banks, AccountRepository accounts, TransferRepository transfers,
                        AuditLogRepository auditLogs) {
        this.banks = banks;
        this.accounts = accounts;
        this.transfers = transfers;
        this.auditLogs = auditLogs;
    }

    public List<BankView> listBanks() {
        return banks.findAll(Sort.by("code")).stream().map(BankView::of).toList();
    }

    public List<AccountView> listAccounts(String bankCode) {
        var result = bankCode == null
                ? accounts.findAllByOrderByBank_CodeAscOwnerNameAsc()
                : accounts.findByBank_CodeOrderByOwnerNameAsc(bankCode);
        return result.stream().map(AccountView::of).toList();
    }

    public AccountView getAccount(String iban) {
        return accounts.findByIban(iban)
                .map(AccountView::of)
                .orElseThrow(() -> new InterbankException(ErrorCode.ACCOUNT_NOT_FOUND,
                        "Account " + iban + " does not exist"));
    }

    public List<TransferView> listTransfers(String iban, TransferStatus status, Integer limit) {
        Specification<Transfer> filter = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (iban != null) {
                predicates.add(cb.or(
                        cb.equal(root.get("sourceAccount").get("iban"), iban),
                        cb.equal(root.get("destinationIban"), iban)));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        var page = PageRequest.of(0, limit == null ? DEFAULT_LIMIT : limit, Sort.by(Sort.Direction.DESC, "createdAt"));
        return transfers.findAll(filter, page).stream().map(TransferView::of).toList();
    }

    /**
     * A transaction is verified when it is COMPLETED and both Kafka events
     * (initiated by the sending bank, settled by the receiving bank) are in the audit log.
     */
    public Verification verify(UUID transactionId) {
        Transfer t = transfers.findById(transactionId)
                .orElseThrow(() -> new InterbankException(ErrorCode.TRANSACTION_NOT_FOUND,
                        "Transaction " + transactionId + " does not exist"));
        List<AuditView> events = auditLogs.findByTransfer_IdOrderByIdAsc(transactionId).stream()
                .map(AuditView::of).toList();

        boolean initiated = events.stream().anyMatch(e -> e.eventType().equals(EventType.TRANSFER_INITIATED.name()));
        boolean settled = events.stream().anyMatch(e -> e.eventType().equals(EventType.TRANSFER_SETTLED.name()));

        String message;
        boolean verified = false;
        switch (t.getStatus()) {
            case PENDING -> message = "Waiting for the receiving bank to settle the transfer";
            case REJECTED -> message = "Rejected by the receiving bank: " + t.getFailureReason()
                    + ". The sender was refunded.";
            default -> {
                verified = initiated && settled;
                message = verified
                        ? "Settled by both banks; initiation and settlement events recorded"
                        : "Settled, audit trail still being recorded";
            }
        }
        return new Verification(TransferView.of(t), verified, message, events);
    }

    public List<AuditView> latestAuditEvents(Integer limit) {
        var page = PageRequest.of(0, limit == null ? DEFAULT_LIMIT : limit, Sort.by(Sort.Direction.DESC, "id"));
        return auditLogs.findAll(page).stream().map(AuditView::of).toList();
    }
}
