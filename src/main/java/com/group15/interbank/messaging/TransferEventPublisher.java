package com.group15.interbank.messaging;

import com.group15.interbank.service.event.TransferEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * Producer side of the messaging layer. Domain events are sent to Kafka only AFTER the
 * database transaction commits, so a consumer can never see a transfer that was rolled back.
 * The transfer id is the record key, which keeps all events of one transfer in order.
 */
@Component
public class TransferEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(TransferEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final KafkaTopicsProperties topics;

    public TransferEventPublisher(KafkaTemplate<String, String> kafka, JsonMapper json, KafkaTopicsProperties topics) {
        this.kafka = kafka;
        this.json = json;
        this.topics = topics;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onTransferEvent(TransferEvent event) {
        publish(event);
    }

    public void publish(TransferEvent event) {
        String topic = switch (event.type()) {
            case TRANSFER_INITIATED -> topics.initiated();
            case TRANSFER_SETTLED -> topics.settled();
        };
        String key = event.transferId().toString();
        String payload = json.writeValueAsString(event);

        kafka.send(topic, key, payload).whenComplete((result, ex) -> {
            if (ex != null) {
                // The transfer stays PENDING; PendingTransferRepublisher will retry it.
                log.error("Failed to publish {} for transfer {}: {}", event.type(), key, ex.getMessage());
            } else {
                log.info("Published {} for transfer {} -> {}-{}@{}", event.type(), key, topic,
                        result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
            }
        });
    }
}
