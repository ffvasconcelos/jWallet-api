package io.github.ffvasconcelos.jwallet.transfer.application;

import io.github.ffvasconcelos.jwallet.transfer.domain.*;
import io.github.ffvasconcelos.jwallet.wallet.domain.Wallet;
import io.github.ffvasconcelos.jwallet.wallet.domain.WalletNotFoundException;
import io.github.ffvasconcelos.jwallet.wallet.domain.WalletRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;

import java.util.Objects;
import java.util.UUID;

@Service
public class TransferService {

    private final WalletRepository walletRepository;
    private final TransferRepository transferRepository;
    private final TransferIdempotencyRepository idempotencyRepository;

    public TransferService(WalletRepository walletRepository, TransferRepository transferRepository,
                           TransferIdempotencyRepository idempotencyRepository) {
        this.walletRepository = walletRepository;
        this.transferRepository = transferRepository;
        this.idempotencyRepository = idempotencyRepository;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Transfer transfer(String idempotencyKey, TransferCommand command) {
        if (idempotencyKey == null || !idempotencyKey.matches("[!-~]{1,128}")) {
            throw new InvalidIdempotencyKeyException();
        }
        validate(command);
        BigDecimal amount = command.amount().setScale(2);
        if (!idempotencyRepository.reserve(idempotencyKey, command.sourceWalletId(),
                command.targetWalletId(), amount)) {
            var previous = idempotencyRepository.find(idempotencyKey);
            if (!previous.matches(command.sourceWalletId(), command.targetWalletId(), amount)) {
                throw new IdempotencyKeyReusedException();
            }
            if (previous.transferId() == null) throw new IllegalStateException("Incomplete committed reservation");
            return findTransfer(previous.transferId());
        }

        // Every transfer locks both wallets in the same UUID order.
        UUID firstId = command.sourceWalletId().compareTo(command.targetWalletId()) < 0
                ? command.sourceWalletId() : command.targetWalletId();
        UUID secondId = firstId.equals(command.sourceWalletId())
                ? command.targetWalletId() : command.sourceWalletId();
        Wallet first = findWallet(firstId);
        Wallet second = findWallet(secondId);
        Wallet sourceWallet = firstId.equals(command.sourceWalletId()) ? first : second;
        Wallet targetWallet = firstId.equals(command.targetWalletId()) ? first : second;

        if (!sourceWallet.hasSufficientBalance(amount)) {
            throw new InsufficientBalanceException();
        }

        sourceWallet.debit(amount);
        targetWallet.credit(amount);

        Transfer transfer = new Transfer(
                UUID.randomUUID(),
                sourceWallet,
                targetWallet,
                amount,
                TransferStatus.COMPLETED
        );

        Transfer saved = transferRepository.save(transfer);
        idempotencyRepository.complete(idempotencyKey, saved.id());
        return saved;
    }

    @Transactional(readOnly = true)
    public Page<Transfer> getWalletHistory(UUID walletId, int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new InvalidPaginationException();
        }
        walletRepository.findById(walletId).orElseThrow(() -> new WalletNotFoundException(walletId));
        PageRequest request = PageRequest.of(page, size,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        return transferRepository.findByWalletId(walletId, request);
    }

    public Iterable<Transfer> getTransfers() {
        return transferRepository.findAll();
    }

    public Transfer findTransfer(UUID transferId) {
        return transferRepository.findById(transferId)
                .orElseThrow(() -> new TransferNotFoundException(transferId));
    }

    private void validate(TransferCommand command) {
        Objects.requireNonNull(command, "Transfer command is required");

        if (command.sourceWalletId() == null || command.targetWalletId() == null) {
            throw new IllegalArgumentException("Source and target wallet ids are required");
        }
        if (command.sourceWalletId().equals(command.targetWalletId())) {
            throw new SameWalletTransferException();
        }
        if (command.amount() == null || command.amount().signum() <= 0 || command.amount().scale() > 2) {
            throw new InvalidTransferAmountException();
        }
    }

    private Wallet findWallet(UUID walletId) {
        return walletRepository.findByIdForUpdate(walletId)
                .orElseThrow(() -> new WalletNotFoundException(walletId));
    }
}
