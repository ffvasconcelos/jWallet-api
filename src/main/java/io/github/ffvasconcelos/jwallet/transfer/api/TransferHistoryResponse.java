package io.github.ffvasconcelos.jwallet.transfer.api;

import io.github.ffvasconcelos.jwallet.transfer.domain.Transfer;
import org.springframework.data.domain.Page;
import java.util.List;

public record TransferHistoryResponse(List<TransferResponse> content, int page, int size,
                                      long totalElements, int totalPages, boolean hasNext) {
    public static TransferHistoryResponse from(Page<Transfer> result) {
        Page<TransferResponse> response = result.map(TransferResponse::from);
        return new TransferHistoryResponse(response.getContent(), response.getNumber(), response.getSize(),
                response.getTotalElements(), response.getTotalPages(), response.hasNext());
    }
}
