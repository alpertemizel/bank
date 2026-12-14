package com.demir.testhub.regression;

import java.time.Instant;

/**
 * Bir testin bir ortamdaki referans yanıtı. Gövde, geçmişteki gibi maskelenmiş haliyle saklanır.
 *
 * @param sourceRunId referansın alındığı çalıştırma kaydı; otomatik oluşturulan ilk referansta null
 */
public record BaselineResponse(
        Long environmentId,
        String environmentName,
        int status,
        String contentType,
        String body,
        Long sourceRunId,
        Instant capturedAt
) {

    static BaselineResponse from(RegressionBaseline baseline) {
        return new BaselineResponse(baseline.getEnvironment().getId(), baseline.getEnvironment().getName(),
                baseline.getStatus(), baseline.getContentType(), baseline.getBody(), baseline.getSourceRunId(),
                baseline.getCapturedAt());
    }
}
