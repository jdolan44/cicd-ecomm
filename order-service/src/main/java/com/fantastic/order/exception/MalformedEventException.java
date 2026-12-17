package com.fantastic.order.exception;

/** A Kafka message that is not a valid event envelope, or lacks a field the handler needs. */
public class MalformedEventException extends RuntimeException {

    public MalformedEventException(String message) {
        super(message);
    }

    public MalformedEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
