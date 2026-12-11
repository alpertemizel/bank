package com.demir.testhub.outbound;

import com.demir.testhub.common.BadRequestException;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SSRF koruması: TestHub'ın hangi adreslere istek atabileceğine karar verir.
 *
 * SSRF (Server-Side Request Forgery): Kullanıcı bize bir URL verir, istek o adrese bizim sunucumuzdan
 * gider. Kontrol olmazsa biri "http://169.254.169.254/..." (bulut sunucusunun gizli bilgi servisi),
 * "http://localhost:8080/actuator" ya da production adresi yazıp sunucumuzu kendi adına kullanabilir.
 *
 * Kurallar:
 * 1. Yalnızca http / https.
 * 2. URL'de kullanıcı adı/şifre olamaz ("https://user:pass@host"). Hem şifre sızdırır hem de
 *    "https://izinli.local@kotu.com" gibi göz yanıltan adreslerde kullanılır.
 * 3. Host, application.yml'daki allowlist'te olmalı (testhub.outbound.allowed-hosts).
 * 4. Adres (IP) şu sınıflardan biri olamaz: 0.0.0.0, loopback (127.x, ::1), link-local
 *    (169.254.x — bulut metadata servisi burada), multicast.
 *    Özel ağ adresleri (10.x, 172.16-31.x, 192.168.x) engellenmez: bankanın DEV/TEST/UAT
 *    sunucuları zaten bu iç ağda. Oralara erişimi allowlist sınırlar.
 *
 * İki aşamalı kontrol:
 * - {@link #validate(String)}: DNS'e sormadan yapılan kontrol. Ortam kaydedilirken kullanılır;
 *   o an VPN'e bağlı olmasan da ortamı tanımlayabilmelisin.
 * - {@link #resolve(String)}: Ayrıca host adını IP'ye çevirip (DNS) her IP'yi kontrol eder.
 *   Gerçek istek atılmadan hemen önce kullanılacak (API Explorer, test motoru). Neden? İzinli bir
 *   host adının DNS kaydı sonradan 127.0.0.1'i gösterecek şekilde değiştirilebilir
 *   ("DNS rebinding"); bu yüzden istek anında çözülen IP'ye de bakmamız gerekir.
 *
 * @Component: Spring bu sınıftan tek bir nesne (bean) oluşturur ve isteyen servislere constructor ile verir.
 */
@Component
public class UrlGuard {

    // Noktalı IPv4 adresi: 4 sayı, aralarında nokta. Ör. 10.20.30.40
    private static final Pattern IPV4 = Pattern.compile("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$");
    // Yalnızca rakam ve noktadan oluşan host. Gerçek bir alan adı böyle olamaz (uzantı sayı olamaz),
    // o yüzden bunları IP gibi ele alıyoruz. "2130706433" (= 127.0.0.1) gibi hileleri de yakalar.
    private static final Pattern DIGITS_AND_DOTS = Pattern.compile("^[0-9.]+$");

    private final List<String> exactHosts = new ArrayList<>();
    // "*.demir.local" deseninden ".demir.local" saklanır; host bu sonekle bitiyorsa izinli.
    private final List<String> wildcardSuffixes = new ArrayList<>();
    private final boolean allowLoopback;

    public UrlGuard(OutboundProperties properties) {
        for (String raw : properties.allowedHosts()) {
            String pattern = normalizeHost(raw);
            if (pattern.isEmpty() || pattern.equals("*") || pattern.equals("*.")) {
                // Uygulama açılırken hata vermek, "her yere izin ver" ayarıyla sessizce çalışmaktan iyidir.
                throw new IllegalArgumentException("Geçersiz allowlist deseni: '" + raw + "'");
            }
            if (pattern.startsWith("*.")) {
                wildcardSuffixes.add(pattern.substring(1));
            } else {
                exactHosts.add(pattern);
            }
        }
        this.allowLoopback = properties.allowLoopback();
    }

    /**
     * DNS'e sormadan URL'yi kontrol eder. Uygun değilse BadRequestException (→ HTTP 400) fırlatır.
     *
     * @return ayrıştırılmış URL
     */
    public URI validate(String url) {
        URI uri;
        try {
            uri = new URI(url.trim());
        } catch (URISyntaxException e) {
            throw new BadRequestException("Geçersiz URL");
        }

        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new BadRequestException("URL http:// veya https:// ile başlamalı");
        }
        if (uri.getRawUserInfo() != null) {
            throw new BadRequestException("URL içinde kullanıcı adı veya şifre olamaz");
        }
        // getHost(): alan adı kurallarına uymayan host'larda (ör. "a_b.local", Türkçe karakter) null döner.
        if (uri.getHost() == null) {
            throw new BadRequestException("URL'de geçerli bir host yok");
        }

        String host = normalizeHost(uri.getHost());
        if (!isInAllowlist(host)) {
            throw new BadRequestException("Bu adrese istek atılmasına izin yok (allowlist dışında): " + host);
        }

        // Host bir IP adresiyse DNS'e gerek yok, adres sınıfını şimdi kontrol edebiliriz.
        InetAddress literal = parseIpLiteral(host);
        if (literal != null) {
            checkAddress(host, literal);
        }
        return uri;
    }

    /**
     * {@link #validate(String)} + host'u DNS ile çözüp her IP'yi kontrol eder.
     * Gerçek istek atılmadan hemen önce çağrılmalı.
     *
     * @return host'un çözüldüğü adresler. İstek bu adreslerden birine atılmalı; tekrar DNS'e sorulursa
     *         arada cevap değişebilir.
     */
    public List<InetAddress> resolve(String url) {
        String host = validate(url).getHost();
        try {
            return resolveHost(host);
        } catch (UnknownHostException e) {
            throw new BadRequestException("Host çözümlenemedi: " + normalizeHost(host));
        }
    }

    /**
     * Yalnızca host adıyla çalışan kontrol: allowlist + DNS çözümleme + her IP'nin kontrolü.
     * HTTP istemcisi bağlantı kurarken bunu çağırır (bkz. GuardedDnsResolver). Böylece kontrol edilen IP ile
     * bağlanılan IP kesinlikle aynıdır; arada DNS cevabı değişse bile.
     *
     * @throws BadRequestException  host veya IP'lerinden biri izinli değilse
     * @throws UnknownHostException host DNS'te bulunamazsa (izin sorunu değil, ağ sorunu)
     */
    public List<InetAddress> resolveHost(String rawHost) throws UnknownHostException {
        String host = normalizeHost(rawHost);
        // HTTP istemcisi IPv6 adresini köşeli parantezsiz verebilir ("fd00::1"); allowlist'te parantezli yazılıyor.
        if (host.contains(":") && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        if (!isInAllowlist(host)) {
            throw new BadRequestException("Bu adrese istek atılmasına izin yok (allowlist dışında): " + host);
        }
        InetAddress literal = parseIpLiteral(host);
        InetAddress[] addresses = literal != null
                ? new InetAddress[]{literal}
                // IPv6 adresleri URL'de köşeli parantez içinde yazılır ("[fd00::1]"); çözümleme parantezsiz ister.
                : InetAddress.getAllByName(stripBrackets(host));
        for (InetAddress address : addresses) {
            checkAddress(host, address);
        }
        return List.of(addresses);
    }

    private boolean isInAllowlist(String host) {
        if (exactHosts.contains(host)) {
            return true;
        }
        for (String suffix : wildcardSuffixes) {
            // host.length() > suffix.length(): "*.demir.local" deseni ".demir.local"un kendisini kapsamasın.
            if (host.endsWith(suffix) && host.length() > suffix.length()) {
                return true;
            }
        }
        return false;
    }

    private void checkAddress(String host, InetAddress address) {
        String reason = null;
        if (address.isAnyLocalAddress()) {
            reason = "0.0.0.0 / :: adresi";
        } else if (address.isLoopbackAddress() && !allowLoopback) {
            reason = "loopback (makinenin kendisi)";
        } else if (address.isLinkLocalAddress()) {
            reason = "link-local (ör. bulut metadata servisi)";
        } else if (address.isMulticastAddress()) {
            reason = "multicast";
        }
        if (reason != null) {
            throw new BadRequestException("Bu adrese istek atılmasına izin yok (" + reason + "): " + host);
        }
    }

    /**
     * Host bir IP adresi ise InetAddress döner, alan adıysa null.
     * InetAddress.getByName'i yalnızca biçimini doğruladığımız metinlerle çağırıyoruz; böylece
     * burada asla DNS sorgusu yapılmaz.
     */
    private static InetAddress parseIpLiteral(String host) {
        try {
            if (host.startsWith("[")) {
                // İçinde ":" olan metni Java doğrudan IPv6 adresi olarak ayrıştırır (DNS'e gitmez).
                // "::ffff:127.0.0.1" gibi IPv4-in-IPv6 adresleri de IPv4'e çevrilir, kontroller onlarda da çalışır.
                return InetAddress.getByName(stripBrackets(host));
            }
            if (DIGITS_AND_DOTS.matcher(host).matches()) {
                Matcher m = IPV4.matcher(host);
                if (!m.matches()) {
                    throw new BadRequestException("Geçersiz IP adresi: " + host);
                }
                byte[] bytes = new byte[4];
                for (int i = 0; i < 4; i++) {
                    String part = m.group(i + 1);
                    int value = Integer.parseInt(part);
                    // "010" gibi baştaki sıfırlar bazı sistemlerde sekizlik (octal) okunur; belirsizlik olmasın.
                    if (value > 255 || (part.length() > 1 && part.startsWith("0"))) {
                        throw new BadRequestException("Geçersiz IP adresi: " + host);
                    }
                    bytes[i] = (byte) value;
                }
                // getByAddress hiçbir zaman DNS'e gitmez.
                return InetAddress.getByAddress(bytes);
            }
            return null;
        } catch (UnknownHostException e) {
            throw new BadRequestException("Geçersiz IP adresi: " + host);
        }
    }

    // Büyük/küçük harf farkını kaldırır, sondaki noktayı atar ("payhub.demir.local." DNS'te aynı host'tur).
    private static String normalizeHost(String host) {
        String h = host.trim().toLowerCase(Locale.ROOT);
        return h.endsWith(".") ? h.substring(0, h.length() - 1) : h;
    }

    private static String stripBrackets(String host) {
        return host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
    }
}
