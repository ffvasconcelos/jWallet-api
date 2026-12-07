package io.github.ffvasconcelos.jwallet.transfer.application;

import io.github.ffvasconcelos.jwallet.transfer.domain.Transfer;
import io.github.ffvasconcelos.jwallet.transfer.domain.TransferRepository;
import io.github.ffvasconcelos.jwallet.transfer.domain.TransferStatus;
import io.github.ffvasconcelos.jwallet.transfer.infrastructure.JpaTransferRepository;
import io.github.ffvasconcelos.jwallet.wallet.domain.Wallet;
import io.github.ffvasconcelos.jwallet.wallet.domain.WalletRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import io.github.ffvasconcelos.jwallet.support.PostgresIntegrationTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import static org.junit.jupiter.api.Assertions.*;

// No test transaction: the service itself must commit or roll back its work.
@PostgresIntegrationTest
@Import(TransferPersistenceTest.PersistenceFailureConfiguration.class)
class TransferPersistenceTest {

    @Autowired private TransferService transferService;
    @Autowired private WalletRepository walletRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired private io.github.ffvasconcelos.jwallet.transfer.domain.TransferIdempotencyRepository idempotency;

    @Autowired private FailureInjectingTransferRepository transferRepository;

    private UUID sourceId;
    private UUID targetId;

    @BeforeEach
    void setUp() {
        sourceId = UUID.randomUUID();
        targetId = UUID.randomUUID();
        transferRepository.failAfterFlush = false;
        walletRepository.save(new Wallet(sourceId, new BigDecimal("100.00")));
        walletRepository.save(new Wallet(targetId, new BigDecimal("20.00")));
    }

    @AfterEach
    void cleanUp() {
        transferRepository.failAfterFlush = false;
        jdbc.update("DELETE FROM transfer_idempotency WHERE source_wallet_id = ? OR target_wallet_id = ?", sourceId, targetId);
        // Remove only rows belonging to this test; preserve demo and user data.
        jdbc.update("DELETE FROM transfers WHERE source_wallet_id IN (?, ?) OR target_wallet_id IN (?, ?)",
                sourceId, targetId, sourceId, targetId);
        jdbc.update("DELETE FROM wallets WHERE id IN (?, ?)", sourceId, targetId);
    }

    @Test
    void commitsBalancesAndTransferWithCreationTimestamp() {
        Transfer transfer = transferService.transfer(UUID.randomUUID().toString(), new TransferCommand(
                sourceId, targetId, new BigDecimal("25.50")
        ));

        assertNotNull(transfer.id());
        assertNotNull(transfer.createdAt());
        assertEquals(TransferStatus.COMPLETED, transfer.status());
        assertBalance(sourceId, "74.50");
        assertBalance(targetId, "45.50");
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM transfers WHERE id = ? AND source_wallet_id = ? "
                        + "AND target_wallet_id = ? AND amount = ? AND status = 'COMPLETED' "
                        + "AND created_at IS NOT NULL",
                Integer.class, transfer.id(), sourceId, targetId, new BigDecimal("25.50")));
        assertEquals(transfer.id(), transferService.findTransfer(transfer.id()).id());
    }

    @Test
    void rollsBackBalancesAndTransferWhenSavingFailsAfterFlush() {
        transferRepository.failAfterFlush = true;

        assertThrows(IllegalStateException.class, () -> transferService.transfer(UUID.randomUUID().toString(),
                new TransferCommand(sourceId, targetId, new BigDecimal("25.50"))
        ));

        assertBalance(sourceId, "100.00");
        assertBalance(targetId, "20.00");
        assertEquals(0, jdbc.queryForObject(
                "SELECT count(*) FROM transfers WHERE source_wallet_id = ?", Integer.class, sourceId));
    }

    @Test
    void replaySurvivesFreshTransactionAndDoesNotDebitTwice() {
        String key = UUID.randomUUID().toString();
        var command = new TransferCommand(sourceId, targetId, new BigDecimal("100.00"));
        Transfer first = transferService.transfer(key, command);
        Transfer replay = transferService.transfer(key, command);
        assertEquals(first.id(), replay.id());
        assertEquals(first.createdAt(), replay.createdAt());
        assertBalance(sourceId, "0.00");
        assertBalance(targetId, "120.00");
        assertThrows(io.github.ffvasconcelos.jwallet.transfer.domain.IdempotencyKeyReusedException.class,
                () -> transferService.transfer(key, new TransferCommand(sourceId, targetId, BigDecimal.ONE)));
    }

    @Test
    void rollbackRemovesReservationAndAllowsRetryWithSameKey() {
        String key = UUID.randomUUID().toString();
        var command = new TransferCommand(sourceId, targetId, new BigDecimal("25.50"));
        transferRepository.failAfterFlush = true;
        assertThrows(IllegalStateException.class, () -> transferService.transfer(key, command));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM transfer_idempotency WHERE idempotency_key = ?",
                Integer.class, key));
        assertBalance(sourceId, "100.00");
        assertBalance(targetId, "20.00");
        transferRepository.failAfterFlush = false;
        transferService.transfer(key, command);
        assertBalance(sourceId, "74.50");
        assertBalance(targetId, "45.50");
    }

    @Test
    void businessRejectionDoesNotKeepKey() {
        String key = UUID.randomUUID().toString();
        assertThrows(io.github.ffvasconcelos.jwallet.transfer.domain.InsufficientBalanceException.class,
                () -> transferService.transfer(key, new TransferCommand(sourceId, targetId, new BigDecimal("101"))));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM transfer_idempotency WHERE idempotency_key = ?",
                Integer.class, key));
        transferService.transfer(key, new TransferCommand(sourceId, targetId, BigDecimal.ONE));
        assertBalance(sourceId, "99.00");
    }

    @Test
    void simultaneousRequestsWithSameKeyCommitOneTransfer() throws Exception {
        String key = UUID.randomUUID().toString();
        var command = new TransferCommand(sourceId, targetId, new BigDecimal("25.50"));
        var start = new java.util.concurrent.CyclicBarrier(4);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<UUID>>();
            for (int i = 0; i < 4; i++) futures.add(executor.submit(() -> {
                start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return transferService.transfer(key, command).id();
            }));
            UUID expected = futures.getFirst().get(10, java.util.concurrent.TimeUnit.SECONDS);
            for (var future : futures) assertEquals(expected, future.get(10, java.util.concurrent.TimeUnit.SECONDS));
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM transfers WHERE source_wallet_id = ?",
                Integer.class, sourceId));
        assertBalance(sourceId, "74.50");
        assertBalance(targetId, "45.50");
    }

    @Test
    void differentKeysCannotOverspendSameWallet() throws Exception {
        var start = new java.util.concurrent.CyclicBarrier(2);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
            for (int i = 0; i < 2; i++) futures.add(executor.submit(() -> {
                start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                try {
                    transferService.transfer(UUID.randomUUID().toString(),
                            new TransferCommand(sourceId, targetId, new BigDecimal("75.00")));
                    return true;
                } catch (io.github.ffvasconcelos.jwallet.transfer.domain.InsufficientBalanceException expected) {
                    return false;
                }
            }));
            int successes = 0;
            for (var future : futures) if (future.get(10, java.util.concurrent.TimeUnit.SECONDS)) successes++;
            assertEquals(1, successes);
        }
        assertBalance(sourceId, "25.00");
        assertBalance(targetId, "95.00");
    }

    @Test
    void timesOutOnUncommittedKeyAndCanRetryAfterOwnerRollback() throws Exception {
        String key = UUID.randomUUID().toString();
        var reserved = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var owner = executor.submit(() -> new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                    .executeWithoutResult(status -> {
                        idempotency.reserve(key, sourceId, targetId, BigDecimal.ONE);
                        reserved.countDown();
                        try {
                            if (!release.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("Owner timed out");
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(e);
                        }
                        status.setRollbackOnly();
                    }));
            try {
                assertTrue(reserved.await(5, java.util.concurrent.TimeUnit.SECONDS));
                assertThrows(io.github.ffvasconcelos.jwallet.transfer.domain.IdempotencyRequestInProgressException.class,
                        () -> transferService.transfer(key, new TransferCommand(sourceId, targetId, BigDecimal.ONE)));
                assertBalance(sourceId, "100.00");
            } finally {
                release.countDown();
            }
            owner.get(5, java.util.concurrent.TimeUnit.SECONDS);
        }
        transferService.transfer(key, new TransferCommand(sourceId, targetId, BigDecimal.ONE));
        assertBalance(sourceId, "99.00");
    }

    private void assertBalance(UUID walletId, String expected) {
        BigDecimal actual = jdbc.queryForObject(
                "SELECT balance FROM wallets WHERE id = ?", BigDecimal.class, walletId);
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class PersistenceFailureConfiguration {
        @Bean
        @Primary
        FailureInjectingTransferRepository failureInjectingTransferRepository(
                JpaTransferRepository delegate, EntityManager entityManager) {
            return new FailureInjectingTransferRepository(delegate, entityManager);
        }
    }

    static class FailureInjectingTransferRepository implements TransferRepository {
        private final JpaTransferRepository delegate;
        private final EntityManager entityManager;
        private boolean failAfterFlush;

        FailureInjectingTransferRepository(JpaTransferRepository delegate, EntityManager entityManager) {
            this.delegate = delegate;
            this.entityManager = entityManager;
        }

        @Override
        public Transfer save(Transfer transfer) {
            Transfer saved = delegate.save(transfer);
            if (failAfterFlush) {
                // Force real SQL writes before failing, so this proves database rollback.
                entityManager.flush();
                throw new IllegalStateException("Simulated failure after transfer flush");
            }
            return saved;
        }

        @Override
        public Optional<Transfer> findById(UUID id) {
            return delegate.findById(id);
        }

        @Override
        public Page<Transfer> findByWalletId(UUID walletId, Pageable pageable) {
            return delegate.findByWalletId(walletId, pageable);
        }

        @Override
        public Iterable<Transfer> findAll() { return delegate.findAll(); }
    }
}
