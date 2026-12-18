package com.demir.testhub.environment;

import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bir ortamın kimlik bilgisi: /api/projects/{projectId}/environments/{environmentId}/credential
 *
 * Her ortamda en fazla bir tane olduğu için yolda id yok ("tekil alt kaynak").
 * - PUT: oluşturur ya da günceller (ikisi aynı işlem: "şu ortamın kimlik bilgisi bu olsun").
 * - DELETE: kaldırır.
 * GET yok: kimlik bilgisinin maskeli özeti zaten ortam yanıtında (EnvironmentResponse.credential) var.
 */
@RestController
@RequiresPermission(Permission.MANAGE)
@RequestMapping("/api/projects/{projectId}/environments/{environmentId}/credential")
public class EnvironmentCredentialController {

    private final EnvironmentCredentialService credentialService;

    public EnvironmentCredentialController(EnvironmentCredentialService credentialService) {
        this.credentialService = credentialService;
    }

    // PUT → 200 + güncel ortam (maskeli kimlik bilgisiyle). Eksik/hatalı alan → 400, ortam yoksa 404.
    @PutMapping
    public EnvironmentResponse save(@PathVariable Long projectId, @PathVariable Long environmentId,
                                    @Valid @RequestBody CredentialRequest request) {
        return credentialService.save(projectId, environmentId, request);
    }

    // DELETE → 204. Kimlik bilgisi zaten yoksa da 204 (sonuç aynı: kimlik bilgisi yok).
    @DeleteMapping
    public ResponseEntity<Void> delete(@PathVariable Long projectId, @PathVariable Long environmentId) {
        credentialService.delete(projectId, environmentId);
        return ResponseEntity.noContent().build();
    }

    // POST → 200 + maskeli token ve süresi. Yalnızca OAuth2 kimlik bilgisinde; değilse 400.
    // Token alınamazsa 502/504 (mesajda sebep: ör. "HTTP 401 döndü (invalid_client)").
    // POST çünkü yan etkisi var: token sunucusuna istek atılır ve alınan token önbelleğe girer.
    @PostMapping("/token-test")
    public TokenTestResponse testToken(@PathVariable Long projectId, @PathVariable Long environmentId) {
        return credentialService.testToken(projectId, environmentId);
    }
}
