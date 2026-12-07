package com.group15.interbank.messaging;

import com.group15.interbank.service.AuditService;
import com.group15.interbank.service.event.TransferEvent;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Independent consumer group that keeps a durable log of every event exchanged
 * between the banks (initiated and settled).
 */
@Component
public class AuditConsumer {

    private final AuditService auditService;
    private final JsonMapper json;

    public AuditConsumer(AuditService auditService, JsonMapper json) {
        this.auditService = auditService;
        this.json = json;
    }

    @KafkaListener(id = "audit-log",
            topics = {"${app.kafka.topics.initiated}", "${app.kafka.topics.settled}"},
            groupId = "${app.kafka.group-prefix}-audit")
    public void onTransferEvent(ConsumerRecord<String, String> record) {
        TransferEvent event = json.readValue(record.value(), TransferEvent.class);
        auditService.record(record.topic(), record.partition(), record.offset(), event, record.value());
    }
}
