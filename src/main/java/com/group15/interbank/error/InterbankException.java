package com.group15.interbank.error;

/** A business rule violation. Translated to a SOAP Fault by the API layer. */
public class InterbankException extends RuntimeException {

    private final ErrorCode code;

    public InterbankException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ErrorCode getCode() {
        return code;
    }
}
