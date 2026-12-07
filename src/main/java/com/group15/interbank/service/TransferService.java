package com.group15.interbank.service;

import com.group15.interbank.domain.Account;
import com.group15.interbank.domain.Bank;
import com.group15.interbank.domain.Transfer;
import com.group15.interbank.domain.TransferStatus;
import com.group15.interbank.error.ErrorCode;
import com.group15.interbank.error.InterbankException;
import com.group15.interbank.repository.AccountRepository;
import com.group15.interbank.repository.BankRepository;
import com.group15.interbank.repository.TransferRepository;
import com.group15.interbank.service.event.TransferEvent;
import com.group15.interbank.service.view.Views.InitiateResult;
import com.group15.interbank.service.view.Views.TransferView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Write side of the interbank flow.
 * <ol>
 *   <li>{@link #initiate}: sending bank validates, debits the sender, stores a PENDING transfer
 *       and raises TRANSFER_INITIATED (sent to Kafka only after the DB commit).</li>
 *   <li>{@link #settle}: receiving bank (Kafka consumer) credits the receiver or refunds the
 *       sender, then raises TRANSFER_SETTLED.</li>
 * </ol>
 */
@Service
public class TransferService {

    private static final Logger log = LoggerFactory.getLogger(TransferService.class);

    private final TransferRepository transfers;
    private final AccountRepository accounts;
    private final BankRepository banks;
    private final ApplicationEventPublisher events;

    public TransferService(TransferRepository transfers, AccountRepository accounts, BankRepository banks,
                           ApplicationEventPublisher events) {
        this.transfers = transfers;
        this.accounts = accounts;
        this.banks = banks;
        this.events = events;
    }

    @Transactional
    public InitiateResult initiate(InitiateTransferCommand cmd) {
        Optional<Transfer> existing = transfers.findByIdempotencyKey(cmd.idempotencyKey());
        if (existing.isPresent()) {
            Transfer t = existing.get();
            if (!t.sameRequestAs(cmd.fromIban(), cmd.toIban(), cmd.toBankCode(), cmd.amount(), cmd.currency())) {
                throw new InterbankException(ErrorCode.IDEMPOTENCY_CONFLICT,
                        "Idempotency key " + cmd.idempotencyKey() + " was already used for a different transfer");
            }
            log.info("Replayed request {} -> existing transfer {}", cmd.idempotencyKey(), t.getId());
            return new InitiateResult(TransferView.of(t), true);
        }

        if (cmd.fromIban().equals(cmd.toIban())) {
            throw new InterbankException(ErrorCode.SAME_ACCOUNT, "Source and destination accounts must differ");
        }
        Account source = accounts.findByIban(cmd.fromIban())
                .orElseThrow(() -> new InterbankException(ErrorCode.ACCOUNT_NOT_FOUND,
                        "Source account " + cmd.fromIban() + " does not exist"));
        if (!source.isActive()) {
            throw new InterbankException(ErrorCode.ACCOUNT_FROZEN, "Source account " + cmd.fromIban() + " is frozen");
        }
        if (!source.getCurrency().equals(cmd.currency())) {
            throw new InterbankException(ErrorCode.CURRENCY_MISMATCH,
                    "Source account currency is " + source.getCurrency() + ", not " + cmd.currency());
        }
        Bank destinationBank = banks.findByCode(cmd.toBankCode())
                .orElseThrow(() -> new InterbankException(ErrorCode.BANK_NOT_FOUND,
                        "Bank " + cmd.toBankCode() + " is not part of the network"));

        source.debit(cmd.amount());
        Transfer transfer = transfers.save(Transfer.initiate(cmd.idempotencyKey(), source, cmd.toIban(),
                destinationBank, cmd.amount(), cmd.currency(), cmd.description()));

        events.publishEvent(TransferEvent.initiated(transfer));
        log.info("Transfer {} initiated: {} {} {} -> {}", transfer.getId(), cmd.amount(), cmd.currency(),
                cmd.fromIban(), cmd.toIban());
        return new InitiateResult(TransferView.of(transfer), false);
    }

    /**
     * Called by the receiving bank's Kafka consumer. Idempotent: an already settled transfer is ignored,
     * so a redelivered message never credits twice.
     */
    @Transactional
    public void settle(UUID transferId) {
        Transfer t = transfers.findById(transferId).orElse(null);
        if (t == null) {
            log.warn("Settlement skipped: transfer {} not found", transferId);
            return;
        }
        if (!t.isPending()) {
            log.info("Settlement skipped: transfer {} already {}", transferId, t.getStatus());
            return;
        }

        Optional<Account> destination = accounts.findByIban(t.getDestinationIban());
        String rejection = rejectionReason(t, destination);
        if (rejection == null) {
            destination.get().credit(t.getAmount());
            t.complete(destination.get());
            log.info("Transfer {} COMPLETED", transferId);
        } else {
            t.getSourceAccount().credit(t.getAmount()); // refund the sender
            t.reject(rejection);
            log.info("Transfer {} REJECTED: {}", transferId, rejection);
        }
        events.publishEvent(TransferEvent.settled(t));
    }

    private static String rejectionReason(Transfer t, Optional<Account> destination) {
        if (destination.isEmpty()
                || !destination.get().getBank().getCode().equals(t.getDestinationBank().getCode())) {
            return "Destination account " + t.getDestinationIban() + " not found at bank "
                    + t.getDestinationBank().getCode();
        }
        if (!destination.get().isActive()) {
            return "Destination account is frozen";
        }
        if (!destination.get().getCurrency().equals(t.getCurrency())) {
            return "Destination account does not accept " + t.getCurrency();
        }
        return null;
    }

    /** Snapshots of transfers that stayed PENDING longer than {@code age}, for re-publishing. */
    @Transactional(readOnly = true)
    public List<TransferEvent> stalePending(Duration age) {
        return transfers.findTop50ByStatusAndCreatedAtBeforeOrderByCreatedAtAsc(
                        TransferStatus.PENDING, Instant.now().minus(age))
                .stream()
                .map(TransferEvent::initiated)
                .toList();
    }
}
