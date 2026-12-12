package com.demir.testhub.execution;

import com.demir.testhub.outbound.HttpHeader;
import com.demir.testhub.outbound.OutboundResponse;
import org.springframework.http.HttpHeaders;

import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * Gönderilmiş bir istek ve yanıtı, MASKELENMEMİŞ haliyle. Yalnızca backend içinde kullanılır
 * (doğrulamalar gerçek değerlere bakmalı). Dışarıya giden hali: ExchangeView (maskeli).
 *
 * @param headers gönderdiğimiz başlıklar (kimlik bilgisi dahil)
 * @param masker  bu isteğin sırlarını bilen maskeleyici; ekrana giden her şey bundan geçmeli
 */
public record Execution(String method, URI uri, List<HttpHeader> headers, OutboundResponse response,
                        SecretMasker masker) {

    public String contentType() {
        return response.firstHeader(HttpHeaders.CONTENT_TYPE);
    }

    /** Gövde metin değil (resim, PDF...). Boş gövde metin sayılır. */
    public boolean binaryBody() {
        return response.body().length > 0 && !isTextual(contentType());
    }

    /** Gövdenin metin hali; ikili yanıtta null. */
    public String bodyText() {
        return binaryBody() ? null : new String(response.body(), charsetOf(contentType()));
    }

    // Content-Type'a göre gövde metin mi? Tip yoksa metin varsayıyoruz (çoğu test API'si JSON döner).
    private static boolean isTextual(String contentType) {
        if (contentType == null) {
            return true;
        }
        String type = contentType.toLowerCase(Locale.ROOT);
        return type.startsWith("text/") || type.contains("json") || type.contains("xml")
                || type.contains("javascript") || type.contains("yaml")
                || type.startsWith("application/x-www-form-urlencoded");
    }

    // "application/json; charset=ISO-8859-9" → ISO-8859-9. Belirtilmemişse veya tanınmıyorsa UTF-8.
    private static Charset charsetOf(String contentType) {
        if (contentType != null) {
            for (String part : contentType.split(";")) {
                String p = part.trim();
                if (p.toLowerCase(Locale.ROOT).startsWith("charset=")) {
                    try {
                        return Charset.forName(p.substring("charset=".length()).replace("\"", "").trim());
                    } catch (IllegalArgumentException ignored) {
                        // Tanınmayan karakter seti: UTF-8 ile devam.
                    }
                }
            }
        }
        return StandardCharsets.UTF_8;
    }

    // Başlıklarda token var; otomatik toString() loglara sızdırmasın.
    @Override
    public String toString() {
        return "Execution[" + method + " " + uri.getRawPath() + " -> " + response.status() + "]";
    }
}
