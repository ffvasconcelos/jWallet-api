package io.github.ffvasconcelos.jwallet.transfer.domain;

public class InvalidIdempotencyKeyException extends RuntimeException {
    public InvalidIdempotencyKeyException() {
        super("Idempotency-Key must contain 1 to 128 visible ASCII characters without spaces");
    }
}
