package com.demir.testhub.outbound;

import com.demir.testhub.common.BadRequestException;
import org.apache.hc.client5.http.DnsResolver;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Apache HttpClient'ın DNS çözümleyicisi: host adını IP'ye çevirirken UrlGuard kurallarını uygular.
 *
 * Neden burada? HTTP istemcisi bağlanmadan hemen önce host'u bu sınıfa sorar ve DÖNEN IP'ye bağlanır.
 * Kontrolü istekten önce ayrıca yapsaydık, kontrol ile bağlantı arasında DNS cevabı değişebilirdi
 * ("DNS rebinding": ilk sorguda 10.20.30.40, ikincisinde 127.0.0.1). Burada ikisi aynı adımdır.
 *
 * Paket içi (public değil): yalnızca OutboundHttpClient kullanır.
 */
class GuardedDnsResolver implements DnsResolver {

    private final UrlGuard urlGuard;

    GuardedDnsResolver(UrlGuard urlGuard) {
        this.urlGuard = urlGuard;
    }

    @Override
    public InetAddress[] resolve(String host) throws UnknownHostException {
        try {
            return urlGuard.resolveHost(host).toArray(new InetAddress[0]);
        } catch (BadRequestException e) {
            // DnsResolver yalnızca UnknownHostException fırlatabilir. İzin hatasını ondan türeyen kendi
            // tipimize sarıyoruz ki OutboundHttpClient bunu "ağ hatası" değil "izin yok" olarak tanısın.
            throw new BlockedHostException(e.getMessage());
        }
    }

    @Override
    public String resolveCanonicalHostname(String host) {
        // Kanonik ad yalnızca Kerberos gibi kimlik doğrulamalarda gerekir; kullanmıyoruz.
        return host;
    }

    /** Host ya da çözüldüğü IP izinli değil. */
    static class BlockedHostException extends UnknownHostException {
        BlockedHostException(String message) {
            super(message);
        }
    }
}
