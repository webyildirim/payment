package com.webyildirim.payment.application;

/** A search was asked for in a way that cannot work. Names the field so a client can show it next to the input. */
public class InvalidSearchException extends RuntimeException {

    private final String field;

    public InvalidSearchException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
