package io.github.ffvasconcelos.jwallet.transfer.application;

import io.github.ffvasconcelos.jwallet.transfer.domain.*;
import io.github.ffvasconcelos.jwallet.wallet.domain.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TransferHistoryServiceTest {
    private WalletRepository wallets;
    private TransferRepository transfers;
    private TransferIdempotencyRepository idempotency;
    private TransferService service;
    private UUID walletId;

    @BeforeEach
    void setUp() {
        wallets = mock(WalletRepository.class);
        transfers = mock(TransferRepository.class);
        idempotency = mock(TransferIdempotencyRepository.class);
        service = new TransferService(wallets, transfers, idempotency);
        walletId = UUID.randomUUID();
    }

    @Test
    void forwardsPaginationWithFixedDescendingDateAndIdWithoutLockingWallet() {
        when(wallets.findById(walletId)).thenReturn(Optional.of(new Wallet(walletId, BigDecimal.ZERO)));
        PageRequest expected = PageRequest.of(2, 10,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        Page<Transfer> result = Page.empty(expected);
        when(transfers.findByWalletId(walletId, expected)).thenReturn(result);
        assertSame(result, service.getWalletHistory(walletId, 2, 10));
        verify(transfers).findByWalletId(walletId, expected);
        verify(wallets, never()).findByIdForUpdate(any());
        verifyNoInteractions(idempotency);
    }

    @Test
    void rejectsInvalidLimitsBeforeDatabaseAccess() {
        for (int[] values : new int[][]{{-1, 20}, {0, 0}, {0, -1}, {0, 101}, {Integer.MAX_VALUE, 100}}) {
            assertThrows(InvalidPaginationException.class,
                    () -> service.getWalletHistory(walletId, values[0], values[1]));
        }
        verifyNoInteractions(wallets, transfers, idempotency);
    }

    @Test
    void missingWalletDoesNotQueryTransferHistory() {
        when(wallets.findById(walletId)).thenReturn(Optional.empty());
        assertThrows(WalletNotFoundException.class, () -> service.getWalletHistory(walletId, 0, 20));
        verifyNoInteractions(transfers, idempotency);
    }

    @Test
    void acceptsMaximumPageSize() {
        when(wallets.findById(walletId)).thenReturn(Optional.of(new Wallet(walletId, BigDecimal.ZERO)));
        when(transfers.findByWalletId(eq(walletId), any())).thenReturn(Page.empty());
        service.getWalletHistory(walletId, 0, 100);
        verify(transfers).findByWalletId(walletId, PageRequest.of(0, 100,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))));
    }
}
