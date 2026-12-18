package com.demir.testhub.token;

import com.demir.testhub.access.SignedInUser;
import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.common.ConflictException;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.user.AppUser;
import com.demir.testhub.user.AppUserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * CI erişim anahtarları. Betik her istekte "Authorization: Bearer thb_..." başlığıyla gönderir.
 *
 * Özet neden şifredeki gibi yavaş bcrypt değil de SHA-256? Anahtar 256 bit rastgele; deneyerek bulunamaz. Her istekte
 * hesaplandığı için hızlı olması gerekir.
 */
@Service
@Transactional
public class ApiTokenService {

    static final String PREFIX = "thb_";
    private static final int MAX_PER_USER = 20;

    private final ApiTokenRepository tokenRepository;
    private final AppUserRepository userRepository;
    private final AuditService auditService;
    private final SecureRandom random = new SecureRandom();

    public ApiTokenService(ApiTokenRepository tokenRepository, AppUserRepository userRepository,
                           AuditService auditService) {
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<ApiTokenResponse> findAll(SignedInUser owner) {
        return tokenRepository.findAllByUserIdOrderByName(owner.id()).stream()
                .map(t -> ApiTokenResponse.from(t, null)).toList();
    }

    public ApiTokenResponse create(SignedInUser owner, ApiTokenRequest request) {
        String name = request.name().trim();
        if (tokenRepository.existsByUserIdAndName(owner.id(), name)) {
            throw new ConflictException("Bu isimde bir erişim anahtarınız zaten var: " + name);
        }
        if (tokenRepository.findAllByUserIdOrderByName(owner.id()).size() >= MAX_PER_USER) {
            throw new ConflictException("En fazla " + MAX_PER_USER + " erişim anahtarınız olabilir. "
                    + "Kullanmadıklarınızı silin.");
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        ApiToken saved = tokenRepository.save(new ApiToken(owner.id(), name, sha256(token),
                token.substring(token.length() - 4), Instant.now().plus(Duration.ofDays(request.days()))));
        auditService.record(null, AuditAction.CREATE, AuditTargetType.API_TOKEN, saved.getId(), name,
                request.days() + " gün geçerli");
        return ApiTokenResponse.from(saved, token);
    }

    /** Anahtar hemen geçersiz olur. Başkasının anahtarı için 404. */
    public void delete(SignedInUser owner, Long id) {
        ApiToken token = tokenRepository.findByIdAndUserId(id, owner.id())
                .orElseThrow(() -> new NotFoundException("Erişim anahtarı bulunamadı: " + id));
        tokenRepository.delete(token);
        auditService.record(null, AuditAction.DELETE, AuditTargetType.API_TOKEN, id, token.getName(), null);
    }

    /** Anahtarın sahibi; anahtar yoksa, süresi dolduysa ya da sahibi kapatıldıysa boş. */
    public Optional<SignedInUser> authenticate(String token) {
        Instant now = Instant.now();
        return tokenRepository.findByTokenHash(sha256(token))
                .filter(t -> t.getExpiresAt().isAfter(now))
                .flatMap(t -> userRepository.findById(t.getUserId())
                        .filter(AppUser::isEnabled)
                        .map(user -> {
                            tokenRepository.touch(t.getId(), now, now.minus(Duration.ofMinutes(1)));
                            return SignedInUser.of(user, t.getName());
                        }));
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Her Java sürümünde SHA-256 bulunur", e);
        }
    }
}
