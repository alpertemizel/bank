package com.demir.testhub.execution;

import com.demir.testhub.outbound.HttpHeader;

import java.util.List;

/**
 * Gönderilen istek ve hedef API'nin yanıtı, ekranda gösterilecek haliyle. Hassas başlıklar ve
 * sırlar maskelenmiştir. API Explorer'ın yanıtı ve test çalıştırma sonucundaki "exchange" alanı.
 *
 * @param status         hedef API'nin döndüğü HTTP durum kodu (ör. 404). Explorer uç noktasının kendisi 200 döner:
 *                       "isteği iletebildim, sonuç bu" demek.
 * @param url            gönderilen tam URL
 * @param requestHeaders bizim gönderdiğimiz başlıklar (kimlik bilgisi dahil, maskeli)
 * @param body           metin gövde; ikili (resim, PDF...) yanıtta null
 * @param bodySize       okunan gövdenin bayt cinsinden boyutu
 * @param bodyTruncated  gövde boyut sınırını aştı, kesildi
 * @param binaryBody     gövde metin değil, gösterilmiyor
 */
public record ExchangeView(
        int status,
        String reason,
        long durationMs,
        String method,
        String url,
        List<HttpHeader> requestHeaders,
        List<HttpHeader> headers,
        String contentType,
        String body,
        int bodySize,
        boolean bodyTruncated,
        boolean binaryBody
) {

    public static ExchangeView from(Execution execution) {
        return from(execution, execution.masker());
    }

    /** masker: isteğin kendi maskeleyicisi yerine ek sırlar eklenmiş olanı (bkz. SecretMasker.withSecrets). */
    public static ExchangeView from(Execution execution, SecretMasker masker) {
        return new ExchangeView(
                execution.response().status(),
                execution.response().reason(),
                execution.response().durationMs(),
                execution.method(),
                masker.maskText(execution.uri().toString()),
                masker.maskHeaders(execution.headers()),
                masker.maskHeaders(execution.response().headers()),
                execution.contentType(),
                masker.maskText(execution.bodyText()),
                execution.response().body().length,
                execution.response().truncated(),
                execution.binaryBody());
    }
}
