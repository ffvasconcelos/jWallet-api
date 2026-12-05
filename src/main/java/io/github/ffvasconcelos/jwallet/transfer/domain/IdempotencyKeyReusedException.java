package io.github.ffvasconcelos.jwallet.transfer.domain;

public class IdempotencyKeyReusedException extends RuntimeException {
    public IdempotencyKeyReusedException() {
        super("Idempotency-Key was already used with different transfer data");
    }
}
