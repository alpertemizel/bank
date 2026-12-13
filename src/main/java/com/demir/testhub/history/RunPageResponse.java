package com.demir.testhub.history;

import java.util.List;

/**
 * Geçmiş listesinin bir sayfası.
 *
 * Spring'in Page nesnesini doğrudan döndürmüyoruz: içinde ekranın ihtiyacı olmayan pek çok alan var
 * ve yapısı Spring sürümüyle değişebilir. Kendi küçük record'umuz API'nin şeklini sabit tutar.
 *
 * @param page          sayfa numarası, 0'dan başlar
 * @param totalElements filtreye uyan toplam kayıt sayısı
 */
public record RunPageResponse(
        List<RunSummaryResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
