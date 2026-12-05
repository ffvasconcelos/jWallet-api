package io.github.ffvasconcelos.jwallet.transfer.domain;

import java.math.BigDecimal;
import java.util.UUID;

public interface TransferIdempotencyRepository {
    boolean reserve(String key, UUID sourceId, UUID targetId, BigDecimal amount);
    RecordedRequest find(String key);
    void complete(String key, UUID transferId);

    record RecordedRequest(UUID sourceId, UUID targetId, BigDecimal amount, UUID transferId) {
        public boolean matches(UUID source, UUID target, BigDecimal value) {
            return sourceId.equals(source) && targetId.equals(target) && amount.compareTo(value) == 0;
        }
    }
}
