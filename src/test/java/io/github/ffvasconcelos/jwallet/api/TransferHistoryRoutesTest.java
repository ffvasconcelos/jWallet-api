package io.github.ffvasconcelos.jwallet.api;

import io.github.ffvasconcelos.jwallet.wallet.application.WalletService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import io.github.ffvasconcelos.jwallet.support.PostgresIntegrationTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// No test transaction: EntityGraph must support DTO mapping after service return.
@PostgresIntegrationTest
@AutoConfigureMockMvc
class TransferHistoryRoutesTest {
    @Autowired private MockMvc mvc;
    @Autowired private WalletService walletService;
    @Autowired private JdbcTemplate jdbc;
    private final List<UUID> walletIds = new ArrayList<>();
    private UUID wallet;
    private UUID peer;
    private UUID emptyWallet;
    private UUID oldest;
    private UUID incoming;
    private UUID newest;

    @BeforeEach
    void setUp() {
        wallet = createWallet();
        peer = createWallet();
        UUID third = createWallet();
        UUID fourth = createWallet();
        emptyWallet = createWallet();
        long prefix = UUID.randomUUID().getMostSignificantBits();
        oldest = new UUID(prefix, 1);
        incoming = new UUID(prefix, 2);
        newest = new UUID(prefix, 3);
        // Fixed IDs and timestamps make the tie-break independent of insertion order.
        insert(oldest, wallet, peer, "2026-01-01T00:00:00Z");
        insert(newest, wallet, third, "2026-01-02T00:00:00Z");
        insert(incoming, peer, wallet, "2026-01-02T00:00:00Z");
        insert(new UUID(prefix, 4), third, fourth, "2026-01-03T00:00:00Z");
    }

    @AfterEach
    void cleanUp() {
        for (UUID id : walletIds) {
            jdbc.update("DELETE FROM transfers WHERE source_wallet_id = ? OR target_wallet_id = ?", id, id);
        }
        for (UUID id : walletIds) jdbc.update("DELETE FROM wallets WHERE id = ?", id);
    }

    @Test
    void paginatesIncomingAndOutgoingWithStableOrderAndFilteredTotals() throws Exception {
        mvc.perform(get("/wallets/{id}/transfers", wallet).param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].id").value(newest.toString()))
                .andExpect(jsonPath("$.content[0].sourceWalletId").value(wallet.toString()))
                .andExpect(jsonPath("$.content[1].id").value(incoming.toString()))
                .andExpect(jsonPath("$.content[1].sourceWalletId").value(peer.toString()))
                .andExpect(jsonPath("$.content[1].targetWalletId").value(wallet.toString()))
                .andExpect(jsonPath("$.content[0].amount").value(5.00))
                .andExpect(jsonPath("$.content[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.content[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.hasNext").value(true));
        mvc.perform(get("/wallets/{id}/transfers", wallet).param("page", "1").param("size", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(oldest.toString()))
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.hasNext").value(false));
        mvc.perform(get("/wallets/{id}/transfers", wallet).param("page", "2").param("size", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.page").value(2)).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void defaultsToFirstPageOfTwentyWithFixedOrdering() throws Exception {
        mvc.perform(get("/wallets/{id}/transfers", wallet))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20)).andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.content[0].id").value(newest.toString()))
                .andExpect(jsonPath("$.content[1].id").value(incoming.toString()))
                .andExpect(jsonPath("$.content[2].id").value(oldest.toString()))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(1)).andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void existingWalletWithoutHistoryReturnsEmptyPage() throws Exception {
        mvc.perform(get("/wallets/{id}/transfers", emptyWallet))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0)).andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void missingWalletReturnsProblemDetail() throws Exception {
        mvc.perform(get("/wallets/{id}/transfers", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void rejectsInvalidParametersWithProblemDetail() throws Exception {
        for (String[] values : new String[][]{{"-1", "20"}, {"0", "0"}, {"0", "-1"}, {"0", "101"},
                {"abc", "20"}, {"0", "abc"}, {"2147483648", "20"}, {"2147483647", "100"}}) {
            mvc.perform(get("/wallets/{id}/transfers", wallet).param("page", values[0]).param("size", values[1]))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(400));
        }
        mvc.perform(get("/wallets/not-a-uuid/transfers"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void acceptsMaximumPageSize() throws Exception {
        mvc.perform(get("/wallets/{id}/transfers", wallet).param("size", "100"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.content", hasSize(3)));
    }

    private UUID createWallet() {
        UUID id = UUID.randomUUID();
        walletIds.add(id);
        walletService.createWallet(id, new BigDecimal("100.00"));
        return id;
    }

    private void insert(UUID id, UUID source, UUID target, String createdAt) {
        jdbc.update("INSERT INTO transfers (id, source_wallet_id, target_wallet_id, amount, status, created_at) "
                        + "VALUES (?, ?, ?, ?, 'COMPLETED', ?)",
                id, source, target, new BigDecimal("5.00"), Timestamp.from(Instant.parse(createdAt)));
    }
}
