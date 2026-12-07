package com.group15.interbank.repository;

import com.group15.interbank.domain.Transfer;
import com.group15.interbank.domain.TransferStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransferRepository extends JpaRepository<Transfer, UUID>, JpaSpecificationExecutor<Transfer> {

    Optional<Transfer> findByIdempotencyKey(String idempotencyKey);

    /** Transfers stuck in PENDING (e.g. Kafka was down when they were created). */
    List<Transfer> findTop50ByStatusAndCreatedAtBeforeOrderByCreatedAtAsc(TransferStatus status, Instant cutoff);
}
