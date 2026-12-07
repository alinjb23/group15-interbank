package com.group15.interbank.messaging;

import com.group15.interbank.service.TransferService;
import com.group15.interbank.service.event.TransferEvent;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * The receiving bank: consumes TRANSFER_INITIATED events and settles them
 * (credit the receiver, or reject and refund the sender).
 */
@Component
public class SettlementConsumer {

    private static final Logger log = LoggerFactory.getLogger(SettlementConsumer.class);

    private final TransferService transferService;
    private final JsonMapper json;

    public SettlementConsumer(TransferService transferService, JsonMapper json) {
        this.transferService = transferService;
        this.json = json;
    }

    @KafkaListener(id = "receiving-bank",
            topics = "${app.kafka.topics.initiated}",
            groupId = "${app.kafka.group-prefix}-receiving-bank")
    public void onTransferInitiated(ConsumerRecord<String, String> record) {
        TransferEvent event = json.readValue(record.value(), TransferEvent.class);
        log.info("Receiving bank got {} for transfer {} (partition {}, offset {})",
                event.type(), event.transferId(), record.partition(), record.offset());
        transferService.settle(event.transferId());
    }
}
