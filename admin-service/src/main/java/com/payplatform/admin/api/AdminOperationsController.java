package com.payplatform.admin.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payplatform.admin.domain.ReconciliationRun;
import com.payplatform.admin.persistence.ReconciliationRunRepository;
import com.payplatform.admin.service.AuditQueryService;
import com.payplatform.admin.service.AuditQueryService.AuditCriteria;
import com.payplatform.admin.service.OperationsService;
import com.payplatform.admin.service.OperationsService.OpsSummary;
import com.payplatform.admin.service.ReconciliationService;
import com.payplatform.admin.service.ReconciliationService.Finding;
import com.payplatform.core.audit.AuditLog;
import com.payplatform.core.error.PlatformException;
import com.payplatform.core.web.PageResponse;
import com.payplatform.notification.domain.DeadLetterEvent;
import com.payplatform.notification.persistence.DeadLetterEventRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Admin - Operations", description = "Reconciliation, audit log and operational monitoring (admin only)")
public class AdminOperationsController {

    public record ReconciliationRunResponse(UUID id, String status, int mismatchCount, List<Finding> findings,
                                            String triggeredBy, Instant startedAt, Instant finishedAt) {
    }

    public record AuditLogResponse(UUID id, String actor, String action, String entityType, String entityId,
                                   UUID merchantId, String details, Instant createdAt) {
        static AuditLogResponse from(AuditLog a) {
            return new AuditLogResponse(a.getId(), a.getActor(), a.getAction(), a.getEntityType(), a.getEntityId(),
                    a.getMerchantId(), a.getDetails(), a.getCreatedAt());
        }
    }

    public record DeadLetterResponse(UUID id, String sourceTopic, Integer partition, Long offset, String messageKey,
                                     String payload, String errorMessage, Instant createdAt) {
        static DeadLetterResponse from(DeadLetterEvent e) {
            return new DeadLetterResponse(e.getId(), e.getSourceTopic(), e.getPartition(), e.getOffset(),
                    e.getMessageKey(), e.getPayload(), e.getErrorMessage(), e.getCreatedAt());
        }
    }

    private final ReconciliationService reconciliation;
    private final ReconciliationRunRepository runs;
    private final AuditQueryService audit;
    private final OperationsService operations;
    private final DeadLetterEventRepository deadLetters;
    private final ObjectMapper objectMapper;

    public AdminOperationsController(ReconciliationService reconciliation, ReconciliationRunRepository runs,
                                     AuditQueryService audit, OperationsService operations,
                                     DeadLetterEventRepository deadLetters, ObjectMapper objectMapper) {
        this.reconciliation = reconciliation;
        this.runs = runs;
        this.audit = audit;
        this.operations = operations;
        this.deadLetters = deadLetters;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/reconciliation/runs")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Run reconciliation now across ledger, payments and refunds")
    public ReconciliationRunResponse runReconciliation() {
        return toResponse(reconciliation.run());
    }

    @GetMapping("/reconciliation/runs")
    @Operation(summary = "Recent reconciliation runs")
    public PageResponse<ReconciliationRunResponse> listRuns(@RequestParam(defaultValue = "0") int page,
                                                            @RequestParam(defaultValue = "20") int size) {
        return PageResponse.of(runs.findAllByOrderByStartedAtDesc(PageRequest.of(page, Math.min(size, 100))),
                this::toResponse);
    }

    @GetMapping("/reconciliation/runs/{runId}")
    @Operation(summary = "Get a reconciliation run with its findings")
    public ReconciliationRunResponse getRun(@PathVariable UUID runId) {
        return toResponse(runs.findById(runId).orElseThrow(() -> PlatformException.notFound("Reconciliation run", runId)));
    }

    @GetMapping("/audit-logs")
    @Operation(summary = "Search the audit log")
    public PageResponse<AuditLogResponse> auditLogs(@RequestParam(required = false) String actor,
                                                    @RequestParam(required = false) String action,
                                                    @RequestParam(required = false) String entityType,
                                                    @RequestParam(required = false) String entityId,
                                                    @RequestParam(required = false) UUID merchantId,
                                                    @RequestParam(required = false)
                                                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                                    @RequestParam(required = false)
                                                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                                    @RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "50") int size) {
        return PageResponse.of(audit.search(new AuditCriteria(actor, action, entityType, entityId, merchantId, from, to),
                        PageRequest.of(page, Math.min(size, 200), Sort.by(Sort.Direction.DESC, "createdAt"))),
                AuditLogResponse::from);
    }

    @GetMapping("/ops/summary")
    @Operation(summary = "Backlogs and stuck work: outbox, webhooks, dead letters, checkouts")
    public OpsSummary opsSummary() {
        return operations.summary();
    }

    @GetMapping("/ops/dead-letters")
    @Operation(summary = "Kafka records routed to dead-letter topics")
    public PageResponse<DeadLetterResponse> deadLetters(@RequestParam(defaultValue = "0") int page,
                                                        @RequestParam(defaultValue = "50") int size) {
        return PageResponse.of(deadLetters.findAllByOrderByCreatedAtDesc(PageRequest.of(page, Math.min(size, 200))),
                DeadLetterResponse::from);
    }

    private ReconciliationRunResponse toResponse(ReconciliationRun run) {
        List<Finding> findings;
        try {
            findings = objectMapper.readValue(run.getDetails(), new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Corrupt reconciliation details for run " + run.getId(), e);
        }
        return new ReconciliationRunResponse(run.getId(), run.getStatus(), run.getMismatchCount(), findings,
                run.getTriggeredBy(), run.getStartedAt(), run.getFinishedAt());
    }
}
