package com.group15.interbank.repository;

import com.group15.interbank.domain.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    boolean existsByTopicAndPartitionAndOffset(String topic, int partition, long offset);

    List<AuditLog> findByTransfer_IdOrderByIdAsc(UUID transferId);
}
