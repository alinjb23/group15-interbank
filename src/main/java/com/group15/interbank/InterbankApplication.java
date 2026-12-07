package com.group15.interbank;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Group 15 - Interbank Payment Service (SOAP API + Kafka messaging + Hibernate/JPA data layer). */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class InterbankApplication {

	public static void main(String[] args) {
		SpringApplication.run(InterbankApplication.class, args);
	}

}
