package com.demir.testhub.execution;

import com.demir.testhub.outbound.HttpHeader;
import com.demir.testhub.outbound.QueryParam;

import java.util.List;
import java.util.Map;

/**
 * Bir ortama gönderilecek isteğin tarifi: API Explorer'ın formu ya da kayıtlı bir test case.
 * Değişkenler ({{...}}) burada artık doldurulmuş olmalı.
 *
 * @param path şablon olabilir: /payments/{paymentId}; değerler pathParams'tan
 */
public record RequestSpec(String method, String path, Map<String, String> pathParams,
                          List<QueryParam> queryParams, List<HttpHeader> headers, String body) {

    public RequestSpec {
        pathParams = pathParams == null ? Map.of() : pathParams;
        queryParams = queryParams == null ? List.of() : queryParams;
        headers = headers == null ? List.of() : headers;
    }

    // Başlıklarda token, gövdede kart numarası olabilir; otomatik toString() loglara sızdırmasın.
    @Override
    public String toString() {
        return "RequestSpec[" + method + " " + path + "]";
    }
}
