package com.payplatform.admin.service;

import com.payplatform.core.audit.AuditLog;
import com.payplatform.core.audit.AuditLogRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class AuditQueryService {

    public record AuditCriteria(String actor, String action, String entityType, String entityId, UUID merchantId,
                                Instant from, Instant to) {
    }

    private final AuditLogRepository repository;

    public AuditQueryService(AuditLogRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Page<AuditLog> search(AuditCriteria c, Pageable pageable) {
        Specification<AuditLog> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (c.actor() != null) {
                p.add(cb.equal(root.get("actor"), c.actor()));
            }
            if (c.action() != null) {
                p.add(cb.equal(root.get("action"), c.action()));
            }
            if (c.entityType() != null) {
                p.add(cb.equal(root.get("entityType"), c.entityType()));
            }
            if (c.entityId() != null) {
                p.add(cb.equal(root.get("entityId"), c.entityId()));
            }
            if (c.merchantId() != null) {
                p.add(cb.equal(root.get("merchantId"), c.merchantId()));
            }
            if (c.from() != null) {
                p.add(cb.greaterThanOrEqualTo(root.get("createdAt"), c.from()));
            }
            if (c.to() != null) {
                p.add(cb.lessThan(root.get("createdAt"), c.to()));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
        return repository.findAll(spec, pageable);
    }
}
