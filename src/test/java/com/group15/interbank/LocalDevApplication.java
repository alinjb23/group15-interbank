package com.group15.interbank;

import org.springframework.boot.SpringApplication;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;

/**
 * Runs the full application locally WITHOUT Docker or a Kafka installation:
 * starts an in-process Kafka broker, then the app (H2 database).
 * <p>
 * {@code ./mvnw spring-boot:test-run}
 * then open http://localhost:8080 (UI), /ws/interbank.wsdl (WSDL), /h2-console (DB).
 */
public final class LocalDevApplication {

    private LocalDevApplication() {
    }

    public static void main(String[] args) {
        EmbeddedKafkaKraftBroker broker = new EmbeddedKafkaKraftBroker(1, 3);
        broker.afterPropertiesSet();
        System.setProperty("spring.kafka.bootstrap-servers", broker.getBrokersAsString());
        Runtime.getRuntime().addShutdownHook(new Thread(broker::destroy));

        SpringApplication.run(InterbankApplication.class, args);
    }
}
