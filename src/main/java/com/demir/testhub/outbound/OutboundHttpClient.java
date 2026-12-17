package com.demir.testhub.outbound;

import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.UpstreamException;
import org.apache.hc.client5.http.ConnectTimeoutException;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.util.Timeout;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Test edilen API'lere HTTP isteği atan TEK yer. API Explorer bugün, test motoru ileride bunu kullanır;
 * böylece güvenlik kuralları her yerde aynıdır:
 *
 * - SSRF: bağlanılacak IP, UrlGuard'dan geçmeden bağlantı kurulmaz (GuardedDnsResolver).
 * - Yönlendirme (3xx) izlenmez: yanıt olduğu gibi döner. İzleseydik, izinli bir sunucu bizi
 *   "Location: http://169.254.169.254/" ile yasak bir adrese gönderebilir, ya da Authorization
 *   başlığımız başka bir sunucuya taşınabilirdi.
 * - Süre sınırları: bağlantı (connect-timeout) ve isteğin tamamı (response-timeout).
 * - Boyut sınırı: yanıt gövdesinin en fazla max-response-size kadarı okunur.
 * - Çerez saklanmaz, otomatik tekrar deneme yok: her istek bağımsız ve bir kez gönderilir. Tekrar denemeye
 *   testin ayarına ve metoduna bakarak üst katman karar verir (bkz. RetryPolicy).
 *
 * Spring uygulama kapanırken public close() metodunu kendisi çağırır; açık bağlantılar kapanır.
 */
@Component
public class OutboundHttpClient implements AutoCloseable {

    private final CloseableHttpClient httpClient;
    private final long responseTimeoutMs;
    private final int maxResponseBytes;

    public OutboundHttpClient(UrlGuard urlGuard, OutboundProperties properties) {
        this.responseTimeoutMs = properties.responseTimeout().toMillis();
        this.maxResponseBytes = Math.toIntExact(properties.maxResponseSize().toBytes());

        ConnectionConfig connectionConfig = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofMilliseconds(properties.connectTimeout().toMillis()))
                // Socket timeout: iki veri parçası arasında en fazla bu kadar beklenir.
                .setSocketTimeout(Timeout.ofMilliseconds(responseTimeoutMs))
                .build();

        // Connection pool: aynı sunucuya yapılan art arda isteklerde TCP/TLS bağlantısını yeniden kullanır.
        PoolingHttpClientConnectionManager connectionManager = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(new GuardedDnsResolver(urlGuard))
                .setDefaultConnectionConfig(connectionConfig)
                .build();

        // "Builder" kalıbı: çok ayarlı bir nesneyi adım adım kurup en sonda build() ile oluşturur.
        // Sistemdeki proxy ayarları kullanılmaz (useSystemProperties() çağırmıyoruz): istek bir proxy'ye
        // giderse DNS'i proxy çözer ve GuardedDnsResolver devre dışı kalırdı.
        this.httpClient = HttpClients.custom()
                .setConnectionManager(connectionManager)
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .disableCookieManagement()
                .setUserAgent("Demir-TestHub")
                .build();
    }

    /**
     * İsteği gönderir. Hedef API'nin her yanıtı (404, 500 dahil) normal sonuçtur.
     *
     * @throws BadRequestException adres izinli değilse (400)
     * @throws UpstreamException   yanıt alınamadıysa: bağlantı hatası (502), zaman aşımı (504)
     */
    public OutboundResponse send(OutboundRequest outbound) {
        HttpUriRequestBase request = new HttpUriRequestBase(outbound.method(), outbound.uri());
        for (HttpHeader header : outbound.headers()) {
            request.addHeader(header.name(), header.value());
        }
        if (outbound.body() != null) {
            // İçerik tipi null: Content-Type başlığını çağıran taraf koyar; Apache kendisi eklemesin.
            request.setEntity(new ByteArrayEntity(outbound.body().getBytes(StandardCharsets.UTF_8), null));
        }

        // Toplam süre sınırı: socket timeout tek tek okumaları sınırlar; yavaş yavaş bayt gönderen bir sunucu
        // isteği sonsuza kadar uzatabilirdi. Süre dolunca isteği iptal ediyoruz (cancel bağlantıyı keser).
        // delayedExecutor: işi belirtilen süre sonra çalıştırır; istek önce biterse timer.cancel ile iptal edilir.
        AtomicBoolean timedOut = new AtomicBoolean(false);
        CompletableFuture<Void> timer = CompletableFuture.runAsync(() -> {
            timedOut.set(true);
            request.cancel();
        }, CompletableFuture.delayedExecutor(responseTimeoutMs, TimeUnit.MILLISECONDS));

        long start = System.nanoTime();
        ClassicHttpResponse response = null;
        try {
            response = httpClient.executeOpen(null, request, null);
            List<HttpHeader> headers = Arrays.stream(response.getHeaders())
                    .map(h -> new HttpHeader(h.getName(), h.getValue()))
                    .toList();

            byte[] body = new byte[0];
            boolean truncated = false;
            HttpEntity entity = response.getEntity();
            if (entity != null) {
                InputStream in = entity.getContent();
                // Sınırdan 1 bayt fazla okumaya çalışıyoruz: okuyabildiysek gövde sınırı aşıyor demektir.
                byte[] read = in.readNBytes(maxResponseBytes + 1);
                truncated = read.length > maxResponseBytes;
                body = truncated ? Arrays.copyOf(read, maxResponseBytes) : read;
                if (truncated) {
                    // Kalanı indirmeden bağlantıyı kes. Normal close() kalan gövdeyi sonuna kadar okumaya çalışırdı.
                    request.cancel();
                }
            }
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            return new OutboundResponse(response.getCode(), response.getReasonPhrase(), headers, body,
                    truncated, durationMs);
        } catch (IOException e) {
            throw translate(e, timedOut.get(), outbound.uri());
        } finally {
            timer.cancel(false);
            closeQuietly(response);
        }
    }

    /**
     * Teknik hatayı kullanıcının anlayacağı bir mesaja çevirir. Mesajlara başlık/gövde koymuyoruz (sır olabilir).
     *
     * Hatanın, istek gönderilmeden ÖNCE mi SONRA mı olduğunu da işaretler (UpstreamException.mayHaveBeenDelivered):
     * bağlantı kurulamadıysa istek sunucuya hiç ulaşmamıştır. Diğer her durumda (zaman aşımı, bağlantının kopması,
     * tanınmayan hata) ulaşmış olabilir: emin olamadığımızda "ulaşmış olabilir" demek bankacılıkta güvenli taraftır.
     */
    private RuntimeException translate(IOException e, boolean timedOut, URI uri) {
        String target = uri.getHost() + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
        GuardedDnsResolver.BlockedHostException blocked = findCause(e, GuardedDnsResolver.BlockedHostException.class);
        if (blocked != null) {
            return new BadRequestException(blocked.getMessage());
        }
        if (timedOut || e instanceof SocketTimeoutException) {
            return new UpstreamException(HttpStatus.GATEWAY_TIMEOUT,
                    "Hedef sistem " + describeTimeout() + " içinde yanıt vermedi: " + target, true);
        }
        if (e instanceof ConnectTimeoutException) {
            return new UpstreamException(HttpStatus.GATEWAY_TIMEOUT, "Hedef sisteme bağlantı zaman aşımına uğradı: " + target);
        }
        if (e instanceof UnknownHostException) {
            return new UpstreamException(HttpStatus.BAD_GATEWAY, "Host çözümlenemedi (DNS/VPN?): " + uri.getHost());
        }
        if (e instanceof ConnectException) {
            return new UpstreamException(HttpStatus.BAD_GATEWAY, "Hedef sisteme bağlanılamadı: " + target);
        }
        if (findCause(e, SSLHandshakeException.class) != null) {
            // El sıkışması bağlantı kurulurken olur: istek henüz gönderilmemiştir.
            return new UpstreamException(HttpStatus.BAD_GATEWAY, "TLS/SSL hatası (sertifika?): " + target);
        }
        if (findCause(e, SSLException.class) != null) {
            return new UpstreamException(HttpStatus.BAD_GATEWAY, "TLS/SSL hatası: " + target, true);
        }
        // Ör. NoHttpResponseException (sunucu yanıt vermeden bağlantıyı kapattı), "Connection reset".
        return new UpstreamException(HttpStatus.BAD_GATEWAY,
                "Hedef sistemle iletişim hatası (" + e.getClass().getSimpleName() + "): " + target, true);
    }

    // 30000 ms → "30 sn"; testlerdeki 500 ms gibi kısa süreler → "500 ms".
    private String describeTimeout() {
        return responseTimeoutMs % 1000 == 0 ? responseTimeoutMs / 1000 + " sn" : responseTimeoutMs + " ms";
    }

    // Exception'lar iç içe sarılabilir (getCause zinciri); istediğimiz tipi zincirin her halkasında arıyoruz.
    private static <T extends Throwable> T findCause(Throwable e, Class<T> type) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return type.cast(t);
            }
        }
        return null;
    }

    private static void closeQuietly(ClassicHttpResponse response) {
        if (response == null) {
            return;
        }
        try {
            response.close();
        } catch (IOException ignored) {
            // Gövde zaten okundu ya da bağlantı bilerek kesildi; kapatırken çıkan hata sonucu değiştirmez.
        }
    }

    @Override
    public void close() throws IOException {
        httpClient.close();
    }
}
