package com.group15.interbank.messaging;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.core.JacksonException;

/**
 * Messaging layer setup: topics are created on startup, and a failing record is retried
 * 3 times (1 s apart) before it is parked on a dead-letter topic ({@code <topic>.dlt}).
 */
@Configuration
public class KafkaConfig {

    @Bean
    public KafkaAdmin.NewTopics interbankTopics(KafkaTopicsProperties topics) {
        return new KafkaAdmin.NewTopics(
                topic(topics.initiated(), topics),
                topic(topics.settled(), topics),
                topic(topics.initiated() + KafkaTopicsProperties.DLT_SUFFIX, topics),
                topic(topics.settled() + KafkaTopicsProperties.DLT_SUFFIX, topics));
    }

    private static NewTopic topic(String name, KafkaTopicsProperties topics) {
        return TopicBuilder.name(name).partitions(topics.partitions()).replicas(topics.replicas()).build();
    }

    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template) {
        var recoverer = new DeadLetterPublishingRecoverer(template,
                (record, ex) -> new TopicPartition(record.topic() + KafkaTopicsProperties.DLT_SUFFIX, -1));
        var handler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 3L));
        // A malformed message will never parse, so retrying it is pointless.
        handler.addNotRetryableExceptions(JacksonException.class, IllegalArgumentException.class);
        return handler;
    }
}
