package com.group15.interbank.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Topic names and sizing, bound from {@code app.kafka.topics.*}. */
@ConfigurationProperties(prefix = "app.kafka.topics")
public record KafkaTopicsProperties(String initiated, String settled, int partitions, int replicas) {

    public static final String DLT_SUFFIX = ".dlt";
}
