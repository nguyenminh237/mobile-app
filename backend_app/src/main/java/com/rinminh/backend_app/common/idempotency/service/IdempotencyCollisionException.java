package com.rinminh.backend_app.common.idempotency.service;

/** Signals the facade to read a committed replay only after the failed transaction rolls back. */
public class IdempotencyCollisionException extends RuntimeException {
    public IdempotencyCollisionException(Throwable cause) { super("Concurrent idempotency reservation.", cause); }
}
