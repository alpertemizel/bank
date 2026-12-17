package com.demir.testhub.testcase;

import com.demir.testhub.outbound.HttpHeader;
import com.demir.testhub.outbound.QueryParam;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * Test case oluşturma ve güncelleme isteğinin gövdesi. İstek alanları ExplorerRequest ile aynı biçimde,
 * böylece Explorer'daki istek olduğu gibi test olarak kaydedilebilir. Ortam yok (çalıştırırken seçilir).
 *
 * Değer alanlarında (path parametresi, query, başlık değeri, gövde) {{degisken}} kullanılabilir;
 * değerler çalıştırırken verilir (bkz. Variables).
 *
 * @param apiEndpointId İsteğe bağlı: testin sınadığı endpoint. Aynı projenin bir endpoint'i olmalı.
 */
public record TestCaseRequest(

        @NotBlank(message = "Test adı boş olamaz")
        @Size(max = 200, message = "Test adı en fazla 200 karakter olabilir")
        String name,

        @Size(max = 2000, message = "Açıklama en fazla 2000 karakter olabilir")
        String description,

        Long apiEndpointId,

        @NotBlank(message = "HTTP method zorunlu")
        String method,

        @NotBlank(message = "Path zorunlu")
        @Size(max = 2000, message = "Path en fazla 2000 karakter olabilir")
        String path,

        Map<String, String> pathParams,

        @Size(max = 50, message = "En fazla 50 query parametresi olabilir")
        List<QueryParam> queryParams,

        @Size(max = 50, message = "En fazla 50 başlık olabilir")
        List<HttpHeader> headers,

        @Size(max = 1_000_000, message = "Gövde en fazla 1.000.000 karakter olabilir")
        String body,

        // Beklenen sonuçlar (durum kodu, JSON alanı, başlık, süre) ve yanıttan çekilecek değişkenler.
        // Gönderilmezse boş liste: test yalnızca isteği gönderir, her yanıtı geçer sayar.
        List<Assertion> assertions,

        List<Extraction> extractions,

        // Regresyon kontrolü: açıksa yanıt referans yanıtla karşılaştırılır. Gönderilmezse (null) kapalı.
        Boolean regressionEnabled,

        // Karşılaştırmada yok sayılacak alanlar, ör. "$.id", "$.items[*].createdAt" (bkz. IgnorePath)
        List<String> regressionIgnorePaths,

        // Geçici hatada (bağlantı hatası, zaman aşımı, 429, 502-504) kaç kez yeniden gönderilsin. Gönderilmezse 0.
        // Yalnızca GET/HEAD/OPTIONS, en fazla RetryPolicy.MAX_RETRIES: veriyi değiştiren istek tekrarlanırsa işlem iki
        // kez yapılabilir. Denetim RetryPolicy.checkRetryAttempts'te (anlaşılır hata mesajı için orada, tek yerde).
        Integer retryAttempts
) {

    // Kayıtta ve logda gövde/başlık değerleri görünmesin (sentetik de olsa kart no benzeri veri olabilir).
    @Override
    public String toString() {
        return "TestCaseRequest[name=" + name + ", method=" + method + ", path=" + path + "]";
    }
}
