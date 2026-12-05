package io.github.ffvasconcelos.jwallet.transfer.domain;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface TransferRepository {
    Transfer save(Transfer transfer);

    Optional<Transfer> findById(UUID id);

    Iterable<Transfer> findAll();

    Page<Transfer> findByWalletId(UUID walletId, Pageable pageable);
}
