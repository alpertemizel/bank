package com.demir.testhub.auth;

import com.demir.testhub.common.ProblemWriter;
import com.demir.testhub.token.ApiTokenService;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfFilter;

/**
 * Spring Security ayarları: "kim olduğu belli mi?" kısmı. "Ne yapabilir?" kısmı access paketinde.
 *
 * Oturum: girişten sonra tarayıcıya yalnızca rastgele bir oturum numarası (çerez) verilir; bilgiler sunucuda durur.
 * Çerez HttpOnly olduğu için sayfadaki JavaScript okuyamaz (application.yml → server.servlet.session.cookie).
 *
 * CSRF (siteler arası istek sahteciliği): başka bir site, açık oturumunuzu kullanıp sizin adınıza istek attırmaya
 * çalışabilir; tarayıcı çerezi kendiliğinden ekler. Önlem: sunucu ayrıca bir XSRF-TOKEN çerezi verir, ekran bunu okuyup
 * X-XSRF-TOKEN başlığında geri gönderir. Başka bir site bu çerezi okuyamaz. Erişim anahtarlı isteklerde gerekmez,
 * çünkü tarayıcı o başlığı kendiliğinden eklemez.
 */
@Configuration
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        // Özetin başına "{bcrypt}" yazar: ileride daha güçlü bir yönteme geçilirse eski özetler yine tanınır.
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityContextRepository contextRepository,
                                            AuthService authService, ApiTokenService apiTokenService,
                                            ProblemWriter problems) throws Exception {
        return http
                .securityContext(c -> c.securityContextRepository(contextRepository))
                .csrf(c -> c.spa().ignoringRequestMatchers(AccountFilter::hasBearer))
                .addFilterBefore(new AccountFilter(authService, apiTokenService, problems), CsrfFilter.class)
                .authorizeHttpRequests(a -> a
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/api/auth/session", "/api/auth/login", "/api/auth/setup").permitAll()
                        .requestMatchers("/actuator/health").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((request, response, ex) ->
                                problems.write(response, HttpStatus.UNAUTHORIZED, "Oturum açmanız gerekiyor"))
                        .accessDeniedHandler((request, response, ex) -> problems.write(response, HttpStatus.FORBIDDEN,
                                "İstek doğrulanamadı. Sayfayı yenileyip tekrar deneyin.")))
                // Kendi giriş ekranımız ve uçlarımız var; Spring'in hazır sayfaları kapalı.
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .build();
    }
}
