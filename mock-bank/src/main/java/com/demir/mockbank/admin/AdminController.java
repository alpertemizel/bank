package com.demir.mockbank.admin;

import com.demir.mockbank.account.AccountStore;
import com.demir.mockbank.common.BankException;
import com.demir.mockbank.transfer.TransferService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;

/**
 * Mock bankanın yönetim uç noktaları: başlangıç haline dönme ve mod değiştirme.
 *
 * Token istemez: yalnızca yerel demo içindir; gerçek bir bankada böyle bir adres olmaz. TestHub
 * senaryosunun ilk adımı olarak da çağrılabilir ("her çalıştırma temiz veriyle başlasın").
 */
@RestController
@RequestMapping("/admin")
class AdminController {

    /** En uzun SLOW gecikmesi: 2 dakika. Daha uzunu bir isteği gereksiz yere asılı tutar. */
    static final long MAX_DELAY_MS = 120_000;

    record ModeRequest(String mode, Long delayMs) {
    }

    record ModeResponse(Mode mode, String description, long slowDelayMs) {
    }

    record ResetResponse(String message, Mode mode) {
    }

    private final AccountStore accountStore;
    private final TransferService transferService;
    private final ModeState modeState;

    AdminController(AccountStore accountStore, TransferService transferService, ModeState modeState) {
        this.accountStore = accountStore;
        this.transferService = transferService;
        this.modeState = modeState;
    }

    /** Hesaplar başlangıç bakiyelerine döner, transferler silinir, mod NORMAL olur. Token'lar geçerli kalır. */
    @PostMapping("/reset")
    ResetResponse reset() {
        transferService.reset();
        accountStore.reset();
        modeState.reset();
        return new ResetResponse("Mock banka başlangıç haline döndü.", modeState.mode());
    }

    @GetMapping("/mode")
    ModeResponse mode() {
        return current();
    }

    /** Ör. {"mode": "SLOW", "delayMs": 5000}. delayMs yalnızca SLOW için anlamlı; yazılmazsa varsayılan. */
    @PutMapping("/mode")
    ModeResponse setMode(@RequestBody ModeRequest request) {
        Mode mode = parseMode(request.mode());
        Duration delay = null;
        if (request.delayMs() != null) {
            if (request.delayMs() < 0 || request.delayMs() > MAX_DELAY_MS) {
                throw BankException.badRequest("INVALID_DELAY", "delayMs 0 ile " + MAX_DELAY_MS + " arasında olmalı.");
            }
            delay = Duration.ofMillis(request.delayMs());
        }
        modeState.set(mode, delay);
        return current();
    }

    private ModeResponse current() {
        Mode mode = modeState.mode();
        return new ModeResponse(mode, mode.description(), modeState.slowDelay().toMillis());
    }

    private static Mode parseMode(String value) {
        if (value != null) {
            // Locale.ROOT önemli: Türkçe yerel ayarda "i".toUpperCase() → "İ" olur ve eşleşme bozulur.
            String name = value.trim().toUpperCase(Locale.ROOT);
            for (Mode mode : Mode.values()) {
                if (mode.name().equals(name)) {
                    return mode;
                }
            }
        }
        throw BankException.badRequest("INVALID_MODE", "Geçerli modlar: " + Arrays.toString(Mode.values()) + ".");
    }
}
