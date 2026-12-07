package com.group15.interbank.api;

import com.group15.interbank.error.ErrorCode;
import com.group15.interbank.error.InterbankException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.ws.soap.server.endpoint.SoapFaultDefinition;

import static org.assertj.core.api.Assertions.assertThat;

/** API layer: exceptions are mapped to the right SOAP fault without leaking internals. */
class InterbankFaultResolverTest {

    private final InterbankFaultResolver resolver = new InterbankFaultResolver();

    @Test
    void businessErrorBecomesClientFaultWithItsMessage() {
        SoapFaultDefinition fault = resolver.getFaultDefinition(null,
                new InterbankException(ErrorCode.INSUFFICIENT_FUNDS, "Account X has insufficient funds"));

        assertThat(fault.getFaultCode()).isEqualTo(SoapFaultDefinition.CLIENT);
        assertThat(fault.getFaultStringOrReason()).isEqualTo("Account X has insufficient funds");
    }

    @Test
    void unexpectedErrorBecomesGenericServerFault() {
        SoapFaultDefinition fault = resolver.getFaultDefinition(null,
                new IllegalStateException("connection string jdbc:secret leaked"));

        assertThat(fault.getFaultCode()).isEqualTo(SoapFaultDefinition.SERVER);
        assertThat(fault.getFaultStringOrReason()).isEqualTo("Internal server error").doesNotContain("jdbc");
    }

    @Test
    void concurrentUpdateIsRetryableServerFault() {
        SoapFaultDefinition fault = resolver.getFaultDefinition(null,
                new ObjectOptimisticLockingFailureException("Account", 1L));

        assertThat(fault.getFaultCode()).isEqualTo(SoapFaultDefinition.SERVER);
        assertThat(fault.getFaultStringOrReason()).contains("retry");
    }

    @Test
    void constraintViolationBecomesClientFault() {
        SoapFaultDefinition fault = resolver.getFaultDefinition(null,
                new DataIntegrityViolationException("duplicate key"));

        assertThat(fault.getFaultCode()).isEqualTo(SoapFaultDefinition.CLIENT);
        assertThat(fault.getFaultStringOrReason()).doesNotContain("duplicate key");
    }
}
