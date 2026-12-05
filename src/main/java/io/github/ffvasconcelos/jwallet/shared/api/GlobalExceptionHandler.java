package io.github.ffvasconcelos.jwallet.shared.api;

import io.github.ffvasconcelos.jwallet.transfer.domain.InsufficientBalanceException;
import io.github.ffvasconcelos.jwallet.transfer.domain.InvalidIdempotencyKeyException;
import io.github.ffvasconcelos.jwallet.transfer.domain.IdempotencyKeyReusedException;
import io.github.ffvasconcelos.jwallet.transfer.domain.IdempotencyRequestInProgressException;
import io.github.ffvasconcelos.jwallet.transfer.domain.InvalidTransferAmountException;
import io.github.ffvasconcelos.jwallet.transfer.domain.InvalidPaginationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import io.github.ffvasconcelos.jwallet.transfer.domain.SameWalletTransferException;
import io.github.ffvasconcelos.jwallet.transfer.domain.TransferNotFoundException;
import io.github.ffvasconcelos.jwallet.wallet.domain.WalletNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(InvalidPaginationException.class)
    public ResponseEntity<ProblemDetail> handleInvalidPagination(InvalidPaginationException exception) {
        return problem(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleInvalidParameter(MethodArgumentTypeMismatchException exception) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid value for parameter: " + exception.getName());
    }

    @ExceptionHandler(InvalidIdempotencyKeyException.class)
    public ResponseEntity<ProblemDetail> handleInvalidKey(InvalidIdempotencyKeyException exception) {
        return problem(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler({IdempotencyKeyReusedException.class, IdempotencyRequestInProgressException.class})
    public ResponseEntity<ProblemDetail> handleIdempotencyConflict(RuntimeException exception) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
        detail.setProperty("code", exception instanceof IdempotencyKeyReusedException
                ? "IDEMPOTENCY_KEY_REUSED" : "IDEMPOTENCY_REQUEST_IN_PROGRESS");
        return ResponseEntity.status(HttpStatus.CONFLICT).body(detail);
    }

    @ExceptionHandler(WalletNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleWalletNotFound(WalletNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler(TransferNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleTransferNotFound(TransferNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler({InsufficientBalanceException.class, SameWalletTransferException.class})
    public ResponseEntity<ProblemDetail> handleUnprocessableRequest(RuntimeException exception) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, exception.getMessage());
    }

    @ExceptionHandler(InvalidTransferAmountException.class)
    public ResponseEntity<ProblemDetail> handleInvalidAmount(InvalidTransferAmountException exception) {
        return problem(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleMethodArgumentNotValid(MethodArgumentNotValidException exception) {
        Map<String, String> errors = exception.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(
                        FieldError::getField,
                        FieldError::getDefaultMessage,
                        (firstMessage, ignoredMessage) -> firstMessage
                ));

        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "Request validation failed"
        );

        problemDetail.setProperty("errors", errors);

        return ResponseEntity.badRequest().body(problemDetail);
    }

    private ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(status, detail);

        return ResponseEntity.status(status).body(problemDetail);
    }
}
