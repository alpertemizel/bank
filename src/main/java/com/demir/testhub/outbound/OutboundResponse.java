package com.demir.testhub.outbound;

import java.util.List;
import java.util.Locale;

/**
 * Test edilen API'nin yanıtı.
 *
 * @param body       ham gövde (bayt). Metne çevirmek çağıranın işi; resim/PDF gibi ikili yanıtlar da olabilir.
 * @param truncated  gövde testhub.outbound.max-response-size'ı aştı ve kesildi
 * @param durationMs isteğin gönderilmesinden gövdenin okunmasının bitişine kadar geçen süre
 */
public record OutboundResponse(int status, String reason, List<HttpHeader> headers, byte[] body,
                               boolean truncated, long durationMs) {

    public OutboundResponse {
        headers = List.copyOf(headers);
    }

    /** Başlık adları büyük/küçük harfe duyarsızdır ("content-type" = "Content-Type"). */
    public String firstHeader(String name) {
        String wanted = name.toLowerCase(Locale.ROOT);
        return headers.stream()
                .filter(h -> h.name().toLowerCase(Locale.ROOT).equals(wanted))
                .map(HttpHeader::value)
                .findFirst()
                .orElse(null);
    }
}
