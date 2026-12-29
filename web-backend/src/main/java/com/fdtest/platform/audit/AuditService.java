package com.fdtest.platform.audit;

import com.fdtest.platform.common.PageResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final AuditLogRepository repository;

    public AuditService(AuditLogRepository repository) {
        this.repository = repository;
    }

    public void record(AuditLog entry) {
        try {
            repository.save(entry);
        } catch (Exception ex) {
            log.warn("failed to persist audit log: {}", ex.getMessage());
        }
    }

    public PageResult<AuditLog> search(String keyword, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "id"));
        Page<AuditLog> result;
        if (keyword == null || keyword.isBlank()) {
            result = repository.findAll(pageable);
        } else {
            String kw = keyword.trim();
            result = repository.findByUsernameContainingIgnoreCaseOrActionContainingIgnoreCaseOrPathContainingIgnoreCase(
                    kw, kw, kw, pageable);
        }
        return new PageResult<>(result.getContent(), result.getTotalElements(), safePage, safeSize);
    }

    public long count() {
        return repository.count();
    }
}
