package com.fdtest.platform.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    Page<AuditLog> findByUsernameContainingIgnoreCaseOrActionContainingIgnoreCaseOrPathContainingIgnoreCase(
            String username, String action, String path, Pageable pageable);
}
