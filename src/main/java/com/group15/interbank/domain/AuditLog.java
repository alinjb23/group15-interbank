package com.group15.interbank.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * One Kafka event as recorded by the audit consumer. The unique (topic, partition, offset)
 * constraint makes the consumer idempotent: a redelivered record is never stored twice.
 */
@Entity
@Table(name = "audit_logs", uniqueConstraints = @UniqueConstraint(
        name = "uk_audit_logs_record", columnNames = {"topic", "partition_no", "offset_no"}))
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transfer_id", nullable = false)
    private Transfer transfer;

    @Column(name = "event_type", nullable = false, length = 32)
    private String eventType;

    @Column(nullable = false, length = 120)
    private String topic;

    @Column(name = "partition_no", nullable = false)
    private int partition;

    @Column(name = "offset_no", nullable = false)
    private long offset;

    @Lob
    @Column(nullable = false)
    private String payload;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    protected AuditLog() {
        // required by JPA
    }

    public AuditLog(Transfer transfer, String eventType, String topic, int partition, long offset, String payload) {
        this.transfer = transfer;
        this.eventType = eventType;
        this.topic = topic;
        this.partition = partition;
        this.offset = offset;
        this.payload = payload;
        this.recordedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Transfer getTransfer() {
        return transfer;
    }

    public String getEventType() {
        return eventType;
    }

    public String getTopic() {
        return topic;
    }

    public int getPartition() {
        return partition;
    }

    public long getOffset() {
        return offset;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }
}
