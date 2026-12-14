package com.demir.testhub.environment;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.crypto.SecretCipher;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Ortam kimlik bilgisi iş kuralları.
 *
 * - Sır (token/şifre/anahtar) veritabanına yalnızca şifreli yazılır (SecretCipher).
 * - API sırrı asla geri döndürmez; yalnızca maskeli halini (CredentialSummary.maskedSecret).
 * - Sır boş gönderilirse ve tip aynıysa eski sır korunur ("değiştirmek istemiyorum" demek).
 */
@Service
@Transactional
public class EnvironmentCredentialService {

    // HTTP başlık adı: harf, rakam ve tire (ör. X-API-Key). Boşluk, ":" veya satır sonu içeren bir ad
    // isteğe sahte başlıklar eklemek için kullanılabilirdi ("header injection").
    private static final Pattern HEADER_NAME = Pattern.compile("^[A-Za-z0-9-]+$");
    // İstemcinin kendisinin yönettiği başlıklar; bunları ezmek isteği bozar.
    private static final Set<String> FORBIDDEN_HEADERS =
            Set.of("host", "content-length", "content-type", "transfer-encoding", "connection");
    // Bu uzunluktan kısa sırların son karakterlerini göstermeyiz; kısa bir sırrın 4 karakteri çok şey ele verir.
    private static final int MIN_LENGTH_TO_SHOW_SUFFIX = 16;

    private final EnvironmentService environmentService;
    private final EnvironmentRepository environmentRepository;
    private final SecretCipher secretCipher;
    private final AuditService auditService;

    public EnvironmentCredentialService(EnvironmentService environmentService,
                                        EnvironmentRepository environmentRepository,
                                        SecretCipher secretCipher, AuditService auditService) {
        this.environmentService = environmentService;
        this.environmentRepository = environmentRepository;
        this.secretCipher = secretCipher;
        this.auditService = auditService;
    }

    public EnvironmentResponse save(Long projectId, Long environmentId, CredentialRequest request) {
        Environment environment = environmentService.getEnvironment(projectId, environmentId);
        AuthType type = request.authType();

        // switch ifadesi (expression): her enum değeri için bir sonuç üretir. Yeni bir AuthType eklenip
        // burası güncellenmezse kod derlenmez; hiçbir tip gözden kaçmaz.
        String username = switch (type) {
            case BASIC -> requireUsername(request.username());
            case BEARER, API_KEY -> null;
        };
        String headerName = switch (type) {
            case API_KEY -> requireHeaderName(request.headerName());
            case BEARER, BASIC -> null;
        };

        String secret = request.secret();
        String encrypted;
        String masked;
        if (secret == null || secret.isEmpty()) {
            // Sır gönderilmedi: yalnızca aynı tipte kayıtlı bir sır varsa onu koruyabiliriz.
            // Tip değiştiyse (ör. BEARER token'ı BASIC şifresi olarak kullanmak) eski sır anlamsızdır.
            if (environment.getAuthType() != type) {
                throw new BadRequestException("Secret zorunlu");
            }
            encrypted = environment.getAuthSecretEncrypted();
            masked = environment.getAuthSecretMasked();
        } else {
            if (secret.isBlank()) {
                throw new BadRequestException("Secret yalnızca boşluktan oluşamaz");
            }
            // Sırrı trim'lemiyoruz: bir şifrenin başındaki/sonundaki boşluk şifrenin parçası olabilir.
            encrypted = secretCipher.encrypt(secret);
            masked = mask(type, secret);
        }

        environment.setCredential(type, username, headerName, encrypted, masked);
        // Kayda yalnızca tür ve "sır değişti mi" yazılır; sırrın kendisi ya da maskeli hali YAZILMAZ.
        boolean secretChanged = secret != null && !secret.isEmpty();
        auditService.record(projectId, AuditAction.CREDENTIAL_SET, AuditTargetType.ENVIRONMENT, environmentId,
                environment.getName(), "Tür: " + type + (secretChanged ? "; sır değiştirildi" : "; sır korundu"));
        return EnvironmentResponse.from(environmentRepository.saveAndFlush(environment));
    }

    public void delete(Long projectId, Long environmentId) {
        Environment environment = environmentService.getEnvironment(projectId, environmentId);
        // @Transactional: metot bitince Hibernate değişen alanları kendisi UPDATE eder ("dirty checking");
        // save() çağırmaya gerek yok.
        environment.clearCredential();
        auditService.record(projectId, AuditAction.CREDENTIAL_DELETE, AuditTargetType.ENVIRONMENT, environmentId,
                environment.getName(), null);
    }

    /**
     * Ortamın kimlik bilgisini çözüp (decrypt) isteğe eklenecek başlığa çevirir. Kimlik bilgisi yoksa boş.
     *
     * Optional: "değer olabilir de olmayabilir de" demenin tip güvenli yolu; null dönüp çağıranın
     * kontrol etmeyi unutmasına izin vermez.
     *
     * Sonuç düz metin sır içerir: yalnızca istek gönderen kod (API Explorer, test motoru) kullanır,
     * asla API yanıtına veya log'a yazılmaz.
     */
    public Optional<AuthHeader> authHeader(Environment environment) {
        if (environment.getAuthType() == null) {
            return Optional.empty();
        }
        String secret = secretCipher.decrypt(environment.getAuthSecretEncrypted());
        AuthHeader header = switch (environment.getAuthType()) {
            case BEARER -> new AuthHeader(HttpHeaders.AUTHORIZATION, "Bearer " + secret, List.of(secret));
            case BASIC -> {
                // Basic: "kullanıcı:şifre" metninin Base64 hali. Base64 şifreleme DEĞİLDİR, herkes geri çözebilir;
                // bu yüzden Base64 halini de maskelenecek sırlar arasına ekliyoruz.
                String encoded = Base64.getEncoder().encodeToString(
                        (environment.getAuthUsername() + ":" + secret).getBytes(StandardCharsets.UTF_8));
                yield new AuthHeader(HttpHeaders.AUTHORIZATION, "Basic " + encoded, List.of(secret, encoded));
            }
            case API_KEY -> new AuthHeader(environment.getAuthHeaderName(), secret, List.of(secret));
        };
        return Optional.of(header);
    }

    private static String requireUsername(String username) {
        if (username == null || username.isBlank()) {
            throw new BadRequestException("BASIC için kullanıcı adı zorunlu");
        }
        String trimmed = username.trim();
        // Basic auth "kullanıcı:şifre" biçimindedir; kullanıcı adında ":" olursa ikisi ayırt edilemez.
        if (trimmed.contains(":")) {
            throw new BadRequestException("Kullanıcı adı ':' içeremez");
        }
        return trimmed;
    }

    private static String requireHeaderName(String headerName) {
        if (headerName == null || headerName.isBlank()) {
            throw new BadRequestException("API_KEY için başlık adı zorunlu");
        }
        String trimmed = headerName.trim();
        if (!HEADER_NAME.matcher(trimmed).matches()) {
            throw new BadRequestException("Başlık adı yalnızca harf, rakam ve '-' içerebilir");
        }
        if (FORBIDDEN_HEADERS.contains(trimmed.toLowerCase(Locale.ROOT))) {
            throw new BadRequestException("Bu başlık adı kullanılamaz: " + trimmed);
        }
        return trimmed;
    }

    /**
     * Ekranda gösterilecek maskeli hal. Şifrelerde (BASIC) hiçbir karakter gösterilmez; uzun token ve
     * anahtarlarda hangisinin kayıtlı olduğunu tanımak için son 4 karakter gösterilir.
     */
    static String mask(AuthType type, String secret) {
        if (type != AuthType.BASIC && secret.length() >= MIN_LENGTH_TO_SHOW_SUFFIX) {
            return "****" + secret.substring(secret.length() - 4);
        }
        return "****";
    }
}
