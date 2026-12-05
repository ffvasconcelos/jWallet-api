package io.github.ffvasconcelos.jwallet.transfer.application;

import io.github.ffvasconcelos.jwallet.transfer.domain.TransferIdempotencyRepository;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// Unit-test fake only: transaction rollback and concurrency require PostgreSQL tests.
class InMemoryIdempotencyRepository implements TransferIdempotencyRepository {
    private final Map<String, RecordedRequest> requests = new HashMap<>();
    public boolean reserve(String key, UUID source, UUID target, BigDecimal amount) {
        return requests.putIfAbsent(key, new RecordedRequest(source, target, amount, null)) == null;
    }
    public RecordedRequest find(String key) { return requests.get(key); }
    public void complete(String key, UUID transferId) {
        var request = requests.get(key);
        requests.put(key, new RecordedRequest(request.sourceId(), request.targetId(), request.amount(), transferId));
    }
}
