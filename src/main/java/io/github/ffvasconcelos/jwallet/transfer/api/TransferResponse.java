package io.github.ffvasconcelos.jwallet.transfer.api;

import io.github.ffvasconcelos.jwallet.transfer.domain.TransferStatus;
import io.github.ffvasconcelos.jwallet.transfer.domain.Transfer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransferResponse(
        UUID id,
        UUID sourceWalletId,
        UUID targetWalletId,
        BigDecimal amount,
        TransferStatus status,
        Instant createdAt
) {
    public static TransferResponse from(Transfer transfer) {
        return new TransferResponse(transfer.id(), transfer.sourceWalletId(), transfer.targetWalletId(),
                transfer.amount(), transfer.status(), transfer.createdAt());
    }
}
