package com.demir.testhub.explorer;

import com.demir.testhub.outbound.HttpHeader;

import java.util.List;

/**
 * Hedef API'nin yanıtı, ekranda gösterilecek haliyle. Hassas başlıklar ve ortamın sırrı maskelenmiştir.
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
public record ExplorerResponse(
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
}
