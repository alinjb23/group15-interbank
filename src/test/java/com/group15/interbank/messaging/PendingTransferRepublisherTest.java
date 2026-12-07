package com.group15.interbank.messaging;

import com.group15.interbank.service.TransferService;
import com.group15.interbank.service.event.TransferEvent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Messaging layer: transfers stuck in PENDING are re-sent to Kafka. */
class PendingTransferRepublisherTest {

    private final TransferService transferService = mock(TransferService.class);
    private final TransferEventPublisher publisher = mock(TransferEventPublisher.class);
    private final PendingTransferRepublisher republisher =
            new PendingTransferRepublisher(transferService, publisher, Duration.ofMinutes(1));

    @Test
    void republishesEveryStalePendingTransfer() {
        TransferEvent first = event();
        TransferEvent second = event();
        when(transferService.stalePending(Duration.ofMinutes(1))).thenReturn(List.of(first, second));

        republisher.republishStalePending();

        verify(publisher).publish(first);
        verify(publisher).publish(second);
    }

    @Test
    void doesNothingWhenNoTransferIsStuck() {
        when(transferService.stalePending(any())).thenReturn(List.of());

        republisher.republishStalePending();

        verify(publisher, never()).publish(any());
    }

    private static TransferEvent event() {
        return new TransferEvent(UUID.randomUUID(), TransferEvent.EventType.TRANSFER_INITIATED, UUID.randomUUID(),
                "TR150001000000000000000001", "G15ABANK", "TR150002000000000000000001", "G15BBANK",
                BigDecimal.TEN, "TRY", "PENDING", null, Instant.now());
    }
}
