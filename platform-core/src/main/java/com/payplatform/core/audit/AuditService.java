package com.payplatform.core.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payplatform.core.security.CurrentActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

/**
 * Records who did what to which entity. Joins the caller's transaction so that an audit entry
 * exists if and only if the audited change committed.
 */
@Service
public class AuditService {

    private final AuditLogRepository repository;
    private final CurrentActor currentActor;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AuditService(AuditLogRepository repository, CurrentActor currentActor, ObjectMapper objectMapper, Clock clock) {
        this.repository = repository;
        this.currentActor = currentActor;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public void record(String action, String entityType, Object entityId, UUID merchantId, Map<String, ?> details) {
        String json;
        try {
            json = details == null || details.isEmpty() ? null : objectMapper.writeValueAsString(details);
        } catch (JsonProcessingException e) {
            json = String.valueOf(details);
        }
        repository.save(new AuditLog(currentActor.name(), action, entityType, String.valueOf(entityId),
                merchantId, json, clock.instant()));
    }
}
