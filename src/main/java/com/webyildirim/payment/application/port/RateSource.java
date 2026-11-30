package com.webyildirim.payment.application.port;

import com.webyildirim.payment.application.RateTable;

/** Where exchange rates come from. The application does not care that it is a central bank's XML file. */
public interface RateSource {

    /** @throws RateSourceException if the rates could not be fetched or made no sense */
    RateTable fetch();

    class RateSourceException extends RuntimeException {

        public RateSourceException(String message) {
            super(message);
        }

        public RateSourceException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
