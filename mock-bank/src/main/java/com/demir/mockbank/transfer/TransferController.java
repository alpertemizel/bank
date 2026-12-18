package com.demir.mockbank.transfer;

import com.demir.mockbank.admin.ModeState;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * Transfer uç noktaları. İş kuralları {@link TransferService}'te; controller yalnızca HTTP'ye çevirir.
 *
 * SLOW modunda oluşturma ve onaylama, işlem YAPILDIKTAN SONRA geciktirilir (bkz. ModeState.delayIfSlow).
 */
@RestController
@RequestMapping("/api/transfers")
class TransferController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String IDEMPOTENT_REPLAYED = "Idempotent-Replayed";

    private final TransferService transferService;
    private final ModeState modeState;

    TransferController(TransferService transferService, ModeState modeState) {
        this.transferService = transferService;
        this.modeState = modeState;
    }

    /** 201 Created + Location başlığı (yeni kaydın adresi). Aynı Idempotency-Key tekrarında da 201 + Idempotent-Replayed: true. */
    @PostMapping
    ResponseEntity<TransferResponse> create(@RequestBody TransferRequest request,
                                            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        TransferService.CreateResult result = transferService.create(request, idempotencyKey);
        modeState.delayIfSlow();
        ResponseEntity.BodyBuilder response = ResponseEntity
                .created(URI.create("/api/transfers/" + result.transfer().transactionId()));
        if (result.replayed()) {
            response.header(IDEMPOTENT_REPLAYED, "true");
        }
        return response.body(result.transfer());
    }

    @GetMapping("/{transactionId}")
    TransferResponse get(@PathVariable String transactionId) {
        return transferService.get(transactionId);
    }

    @PostMapping("/{transactionId}/confirm")
    TransferResponse confirm(@PathVariable String transactionId) {
        TransferResponse response = transferService.confirm(transactionId);
        modeState.delayIfSlow();
        return response;
    }

    @PostMapping("/{transactionId}/cancel")
    TransferResponse cancel(@PathVariable String transactionId) {
        return transferService.cancel(transactionId);
    }
}
