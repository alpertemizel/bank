package com.demir.testhub.outbound;

import java.net.URI;
import java.util.List;

/**
 * Test edilen API'ye gidecek istek. URL'si tamamen hazırdır (base URL + path + query).
 *
 * @param body null ise gövde gönderilmez. Content-Type başlığını çağıran taraf koyar.
 */
public record OutboundRequest(String method, URI uri, List<HttpHeader> headers, String body) {

    public OutboundRequest {
        headers = List.copyOf(headers);
    }

    // Başlıklarda token olabilir; record'un otomatik toString()'i loglara sızdırmasın.
    @Override
    public String toString() {
        return "OutboundRequest[" + method + " " + uri.getScheme() + "://" + uri.getAuthority() + uri.getRawPath() + "]";
    }
}
