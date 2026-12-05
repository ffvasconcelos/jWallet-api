package io.github.ffvasconcelos.jwallet.transfer.infrastructure;

import io.github.ffvasconcelos.jwallet.transfer.domain.IdempotencyRequestInProgressException;
import io.github.ffvasconcelos.jwallet.transfer.domain.TransferIdempotencyRepository;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.UUID;

@Repository
public class PostgresTransferIdempotencyRepository implements TransferIdempotencyRepository {
    private final EntityManager entityManager;
    private final long lockTimeoutMs;

    public PostgresTransferIdempotencyRepository(EntityManager entityManager,
            @Value("${jwallet.idempotency.lock-timeout-ms:2000}") long lockTimeoutMs) {
        if (lockTimeoutMs <= 0) throw new IllegalArgumentException("Idempotency lock timeout must be positive");
        this.entityManager = entityManager;
        this.lockTimeoutMs = lockTimeoutMs;
    }

    @Override
    public boolean reserve(String key, UUID sourceId, UUID targetId, BigDecimal amount) {
        String previousTimeout = (String) entityManager.createNativeQuery(
                "SELECT current_setting('lock_timeout')").getSingleResult();
        setLockTimeout(lockTimeoutMs + "ms");
        try {
            int inserted = entityManager.createNativeQuery("""
                    INSERT INTO transfer_idempotency
                        (idempotency_key, source_wallet_id, target_wallet_id, amount)
                    VALUES (:key, :source, :target, :amount)
                    ON CONFLICT (idempotency_key) DO NOTHING
                    """)
                    .setParameter("key", key).setParameter("source", sourceId)
                    .setParameter("target", targetId).setParameter("amount", amount)
                    .executeUpdate();
            // Restrict the timeout to the key reservation, not subsequent wallet locks.
            setLockTimeout(previousTimeout);
            return inserted == 1;
        } catch (RuntimeException failure) {
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof SQLException sql && "55P03".equals(sql.getSQLState())) {
                    throw new IdempotencyRequestInProgressException();
                }
            }
            // The failed transaction must roll back before any further database access.
            throw failure;
        }
    }

    private void setLockTimeout(String value) {
        entityManager.createNativeQuery("SELECT set_config('lock_timeout', :value, true)")
                .setParameter("value", value).getSingleResult();
    }

    @Override
    public RecordedRequest find(String key) {
        // Separate statement: READ COMMITTED sees the winner after the insert waited.
        Object[] row = (Object[]) entityManager.createNativeQuery("""
                SELECT source_wallet_id, target_wallet_id, amount, transfer_id
                FROM transfer_idempotency WHERE idempotency_key = :key
                """).setParameter("key", key).getSingleResult();
        return new RecordedRequest((UUID) row[0], (UUID) row[1], (BigDecimal) row[2], (UUID) row[3]);
    }

    @Override
    public void complete(String key, UUID transferId) {
        // Flush the JPA insert before the native update checks its foreign key.
        entityManager.flush();
        int updated = entityManager.createNativeQuery("""
                UPDATE transfer_idempotency SET transfer_id = :transfer
                WHERE idempotency_key = :key AND transfer_id IS NULL
                """).setParameter("transfer", transferId).setParameter("key", key).executeUpdate();
        if (updated != 1) throw new IllegalStateException("Idempotency reservation was not completed");
    }
}
