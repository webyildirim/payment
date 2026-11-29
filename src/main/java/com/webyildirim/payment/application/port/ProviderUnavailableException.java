package com.webyildirim.payment.application.port;

/**
 * The provider did not give us an answer. The money may or may not have moved, so this is never
 * treated as a decline. The call is retried with the same reference until we get a real answer.
 */
public class ProviderUnavailableException extends RuntimeException {

    public ProviderUnavailableException(String message) {
        super(message);
    }

    public ProviderUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
