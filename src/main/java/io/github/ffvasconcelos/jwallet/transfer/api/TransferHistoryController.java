package io.github.ffvasconcelos.jwallet.transfer.api;

import io.github.ffvasconcelos.jwallet.transfer.application.TransferService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.UUID;

@RestController
@RequestMapping("/wallets/{id}/transfers")
public class TransferHistoryController {
    private final TransferService transferService;

    public TransferHistoryController(TransferService transferService) {
        this.transferService = transferService;
    }

    @GetMapping
    public TransferHistoryResponse history(@PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return TransferHistoryResponse.from(transferService.getWalletHistory(id, page, size));
    }
}
