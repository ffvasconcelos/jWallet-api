package io.github.ffvasconcelos.jwallet.transfer.domain;

public class InvalidPaginationException extends RuntimeException {
    public InvalidPaginationException() {
        super("page must be non-negative, size must be between 1 and 100, and page * size must not exceed 2147483647");
    }
}
