package com.group15.interbank.messaging;

import com.group15.interbank.service.event.TransferEvent;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Messaging layer: the Kafka message contract survives a JSON round trip without losing precision. */
class TransferEventJsonTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void roundTripsEventAsJson() {
        TransferEvent event = new TransferEvent(UUID.randomUUID(), TransferEvent.EventType.TRANSFER_INITIATED,
                UUID.randomUUID(), "TR150001000000000000000001", "G15ABANK", "TR150002000000000000000001",
                "G15BBANK", new BigDecimal("150.25"), "TRY", "PENDING", null, Instant.parse("2026-12-06T10:15:30Z"));

        String payload = json.writeValueAsString(event);
        TransferEvent parsed = json.readValue(payload, TransferEvent.class);

        assertThat(payload).contains("\"type\":\"TRANSFER_INITIATED\"").contains("150.25");
        assertThat(parsed).isEqualTo(event);
    }

    @Test
    void malformedPayloadFailsWithJacksonException() {
        // KafkaConfig marks JacksonException as non-retryable, so such a record goes straight to the DLT.
        assertThatThrownBy(() -> json.readValue("not-json", TransferEvent.class))
                .isInstanceOf(JacksonException.class);
    }
}
