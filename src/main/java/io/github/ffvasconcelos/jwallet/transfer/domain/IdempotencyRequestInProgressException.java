package io.github.ffvasconcelos.jwallet.transfer.domain;

public class IdempotencyRequestInProgressException extends RuntimeException {
    public IdempotencyRequestInProgressException() {
        super("A request with this Idempotency-Key is still in progress; retry with the same key and data");
    }
}
