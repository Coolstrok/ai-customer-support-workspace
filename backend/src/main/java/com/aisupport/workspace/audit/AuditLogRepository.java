package com.aisupport.workspace.audit;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/**
 * Deliberately not a {@code JpaRepository}: the audit log is append-only (FR-AUD-3), so only insert and read
 * methods exist. Filtered admin queries are added with the audit API (task 7.7).
 */
public interface AuditLogRepository extends Repository<AuditLog, Long> {

    AuditLog save(AuditLog entry);

    Optional<AuditLog> findById(Long id);

    Page<AuditLog> findAll(Pageable pageable);

    long count();
}
