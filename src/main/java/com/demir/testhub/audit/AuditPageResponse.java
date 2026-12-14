package com.demir.testhub.audit;

import java.util.List;

/** Denetim kaydının bir sayfası (bkz. RunPageResponse: Spring'in Page nesnesini dışarı açmıyoruz). */
public record AuditPageResponse(
        List<AuditEventResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
