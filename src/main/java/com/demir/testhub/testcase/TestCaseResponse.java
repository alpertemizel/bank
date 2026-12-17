package com.demir.testhub.testcase;

import com.demir.testhub.outbound.HttpHeader;
import com.demir.testhub.outbound.QueryParam;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** API'nin dışarıya döndüğü test case görünümü. */
public record TestCaseResponse(
        Long id,
        Long projectId,
        Long apiEndpointId,
        String name,
        String description,
        String method,
        String path,
        Map<String, String> pathParams,
        List<QueryParam> queryParams,
        List<HttpHeader> headers,
        String body,
        List<Assertion> assertions,
        List<Extraction> extractions,
        boolean regressionEnabled,
        List<String> regressionIgnorePaths,
        int retryAttempts,
        Instant createdAt,
        Instant updatedAt
) {

    static TestCaseResponse from(TestCase testCase) {
        return new TestCaseResponse(
                testCase.getId(),
                testCase.getProject().getId(),
                // Bağlı endpoint yoksa null. Varsa LAZY nesnenin id'sini okumak ek sorgu atmaz.
                testCase.getApiEndpoint() == null ? null : testCase.getApiEndpoint().getId(),
                testCase.getName(),
                testCase.getDescription(),
                testCase.getHttpMethod(),
                testCase.getPath(),
                testCase.getPathParams(),
                testCase.getQueryParams(),
                testCase.getHeaders(),
                testCase.getBody(),
                testCase.getAssertions(),
                testCase.getExtractions(),
                testCase.isRegressionEnabled(),
                testCase.getRegressionIgnorePaths(),
                testCase.getRetryAttempts(),
                testCase.getCreatedAt(),
                testCase.getUpdatedAt()
        );
    }
}
