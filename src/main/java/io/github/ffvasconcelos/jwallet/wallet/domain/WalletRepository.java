package io.github.ffvasconcelos.jwallet.wallet.domain;

import java.util.Optional;
import java.util.UUID;

public interface WalletRepository {

    Optional<Wallet> findById(UUID walletId);

    Optional<Wallet> findByIdForUpdate(UUID walletId);

    Wallet save(Wallet wallet);

    Iterable<Wallet> findAll();
}
