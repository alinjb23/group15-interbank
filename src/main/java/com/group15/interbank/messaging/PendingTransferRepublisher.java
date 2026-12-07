package com.group15.interbank.messaging;

import com.group15.interbank.service.TransferService;
import com.group15.interbank.service.event.TransferEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * Safety net for the after-commit publish: if Kafka was unreachable when a transfer was created,
 * it stays PENDING and is re-published here. Settlement is idempotent, so duplicates are harmless.
 */
@Component
public class PendingTransferRepublisher {

    private static final Logger log = LoggerFactory.getLogger(PendingTransferRepublisher.class);

    private final TransferService transferService;
    private final TransferEventPublisher publisher;
    private final Duration staleAfter;

    public PendingTransferRepublisher(TransferService transferService, TransferEventPublisher publisher,
                                      @Value("${app.recovery.stale-after:PT1M}") Duration staleAfter) {
        this.transferService = transferService;
        this.publisher = publisher;
        this.staleAfter = staleAfter;
    }

    @Scheduled(fixedDelayString = "${app.recovery.interval:PT30S}", initialDelayString = "${app.recovery.interval:PT30S}")
    public void republishStalePending() {
        List<TransferEvent> stale = transferService.stalePending(staleAfter);
        if (!stale.isEmpty()) {
            log.warn("Re-publishing {} transfer(s) stuck in PENDING", stale.size());
            stale.forEach(publisher::publish);
        }
    }
}
