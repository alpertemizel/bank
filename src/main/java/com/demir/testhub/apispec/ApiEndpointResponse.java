package com.demir.testhub.apispec;

public record ApiEndpointResponse(
        Long id,
        Long apiSpecId,
        String httpMethod,
        String path,
        String operationId,
        String summary,
        String tag,
        boolean deprecated
) {

    static ApiEndpointResponse from(ApiEndpoint endpoint) {
        return new ApiEndpointResponse(
                endpoint.getId(),
                endpoint.getApiSpec().getId(),
                endpoint.getHttpMethod(),
                endpoint.getPath(),
                endpoint.getOperationId(),
                endpoint.getSummary(),
                endpoint.getTag(),
                endpoint.isDeprecated()
        );
    }
}
