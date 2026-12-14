package com.demir.testhub.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** audit_event tablosuna erişim. Sayfalama için bkz. RunRecordRepository'deki açıklama. */
public interface AuditEventRepository extends JpaRepository<AuditEvent, Long> {

    Page<AuditEvent> findAllByProjectId(Long projectId, Pageable pageable);
}
