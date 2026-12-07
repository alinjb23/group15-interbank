package com.group15.interbank.api;

import com.group15.interbank.error.ErrorCode;
import com.group15.interbank.error.InterbankException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.ws.soap.SoapFault;
import org.springframework.ws.soap.SoapFaultDetail;
import org.springframework.ws.soap.server.endpoint.AbstractSoapFaultDefinitionExceptionResolver;
import org.springframework.ws.soap.server.endpoint.SoapFaultDefinition;

import javax.xml.namespace.QName;
import java.util.Locale;

/**
 * Turns exceptions into SOAP Faults with a machine-readable {@code <code>} in the fault detail.
 * Business errors become Client faults; unexpected errors become a generic Server fault
 * (internal details are logged, never sent to the caller).
 */
@Component
public class InterbankFaultResolver extends AbstractSoapFaultDefinitionExceptionResolver {

    private static final Logger log = LoggerFactory.getLogger(InterbankFaultResolver.class);
    private static final QName CODE = new QName(WebServiceConfig.NAMESPACE, "code");

    public InterbankFaultResolver() {
        setOrder(Ordered.HIGHEST_PRECEDENCE);
    }

    @Override
    protected SoapFaultDefinition getFaultDefinition(Object endpoint, Exception ex) {
        ErrorCode code = codeOf(ex);
        String message = ex instanceof InterbankException ? ex.getMessage() : publicMessage(code);
        if (code == ErrorCode.INTERNAL_ERROR) {
            log.error("Unexpected error in SOAP endpoint", ex);
        } else {
            log.warn("SOAP fault {}: {}", code, ex.getMessage());
        }
        SoapFaultDefinition definition = new SoapFaultDefinition();
        definition.setFaultCode(code.isClientError() ? SoapFaultDefinition.CLIENT : SoapFaultDefinition.SERVER);
        definition.setFaultStringOrReason(message);
        definition.setLocale(Locale.ENGLISH);
        return definition;
    }

    @Override
    protected void customizeFault(Object endpoint, Exception ex, SoapFault fault) {
        SoapFaultDetail detail = fault.addFaultDetail();
        detail.addFaultDetailElement(CODE).addText(codeOf(ex).name());
    }

    private static ErrorCode codeOf(Exception ex) {
        if (ex instanceof InterbankException ie) {
            return ie.getCode();
        }
        if (ex instanceof OptimisticLockingFailureException) {
            return ErrorCode.CONCURRENT_UPDATE;
        }
        if (ex instanceof DataIntegrityViolationException) {
            return ErrorCode.DUPLICATE_REQUEST;
        }
        return ErrorCode.INTERNAL_ERROR;
    }

    private static String publicMessage(ErrorCode code) {
        return switch (code) {
            case CONCURRENT_UPDATE -> "The account was modified concurrently, please retry";
            case DUPLICATE_REQUEST -> "The request conflicts with existing data";
            default -> "Internal server error";
        };
    }
}
