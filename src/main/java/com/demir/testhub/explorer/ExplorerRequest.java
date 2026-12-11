package com.demir.testhub.explorer;

import com.demir.testhub.outbound.HttpHeader;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * API Explorer'dan gönderilecek istek: POST /api/projects/{projectId}/explorer/send
 *
 * Örnek:
 * {
 *   "environmentId": 3,
 *   "method": "GET",
 *   "path": "/payments/{paymentId}",
 *   "pathParams": {"paymentId": "PAY-001"},
 *   "queryParams": [{"name": "expand", "value": "items"}],
 *   "headers": [{"name": "Accept", "value": "application/json"}],
 *   "body": null
 * }
 *
 * Tam URL'yi istemci değil backend kurar: ortamın base URL'i + path. Böylece kullanıcı
 * ortamın dışındaki bir adrese istek atamaz.
 *
 * @param path        OpenAPI'deki gibi şablon olabilir: {paymentId} gibi parçalar pathParams'tan doldurulur.
 * @param queryParams Liste (Map değil): aynı parametre birden fazla kez gelebilir (?status=A&status=B).
 */
public record ExplorerRequest(

        @NotNull(message = "Ortam seçilmeli")
        Long environmentId,

        @NotBlank(message = "HTTP method zorunlu")
        String method,

        @NotBlank(message = "Path zorunlu")
        @Size(max = 2000, message = "Path en fazla 2000 karakter olabilir")
        String path,

        Map<String, String> pathParams,

        @Size(max = 50, message = "En fazla 50 query parametresi gönderilebilir")
        List<QueryParam> queryParams,

        @Size(max = 50, message = "En fazla 50 başlık gönderilebilir")
        List<HttpHeader> headers,

        @Size(max = 1_000_000, message = "Gövde en fazla 1.000.000 karakter olabilir")
        String body
) {

    // Gönderilmeyen alanlar null gelir; boş koleksiyonla değiştirip servisteki null kontrollerinden kurtuluyoruz.
    public ExplorerRequest {
        pathParams = pathParams == null ? Map.of() : pathParams;
        queryParams = queryParams == null ? List.of() : queryParams;
        headers = headers == null ? List.of() : headers;
    }

    // Başlıklarda token, gövdede kart numarası olabilir; otomatik toString() loglara sızdırmasın.
    @Override
    public String toString() {
        return "ExplorerRequest[environmentId=" + environmentId + ", method=" + method + ", path=" + path + "]";
    }

    public record QueryParam(String name, String value) {
    }
}
