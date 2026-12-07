package com.group15.interbank.service;

import com.group15.interbank.domain.AuditLog;
import com.group15.interbank.repository.AuditLogRepository;
import com.group15.interbank.repository.TransferRepository;
import com.group15.interbank.service.event.TransferEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Persists every Kafka event exactly once (deduplicated by topic/partition/offset). */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final AuditLogRepository auditLogs;
    private final TransferRepository transfers;

    public AuditService(AuditLogRepository auditLogs, TransferRepository transfers) {
        this.auditLogs = auditLogs;
        this.transfers = transfers;
    }

    @Transactional
    public void record(String topic, int partition, long offset, TransferEvent event, String rawPayload) {
        if (auditLogs.existsByTopicAndPartitionAndOffset(topic, partition, offset)) {
            log.debug("Audit skipped duplicate record {}-{}@{}", topic, partition, offset);
            return;
        }
        transfers.findById(event.transferId()).ifPresentOrElse(
                transfer -> auditLogs.save(new AuditLog(transfer, event.type().name(), topic, partition, offset,
                        rawPayload)),
                () -> log.warn("Audit skipped: transfer {} not found", event.transferId()));
    }
}
