package com.demir.testhub.token;

import com.demir.testhub.access.AccessService;
import com.demir.testhub.access.SignedIn;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Kullanıcının KENDİ erişim anahtarları. Anahtarla yeni anahtar üretilemez (token = false). */
@RestController
@RequestMapping("/api/tokens")
@SignedIn(token = false)
public class ApiTokenController {

    private final ApiTokenService tokenService;
    private final AccessService accessService;

    public ApiTokenController(ApiTokenService tokenService, AccessService accessService) {
        this.tokenService = tokenService;
        this.accessService = accessService;
    }

    @GetMapping
    public List<ApiTokenResponse> list() {
        return tokenService.findAll(accessService.user());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiTokenResponse create(@Valid @RequestBody ApiTokenRequest request) {
        return tokenService.create(accessService.user(), request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        tokenService.delete(accessService.user(), id);
    }
}
