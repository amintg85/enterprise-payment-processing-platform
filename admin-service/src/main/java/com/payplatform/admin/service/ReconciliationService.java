package com.payplatform.admin.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payplatform.admin.domain.ReconciliationRun;
import com.payplatform.admin.persistence.ReconciliationRunRepository;
import com.payplatform.core.audit.AuditService;
import com.payplatform.core.security.CurrentActor;
import com.payplatform.ledger.service.LedgerIntegrityService;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Cross-module reconciliation between payments, refunds and the ledger.
 *
 * <p>Runs in a single REPEATABLE READ transaction so every check sees the same snapshot. The
 * queries scan full tables; making reconciliation incremental is an open engineering task.
 */
@Service
public class ReconciliationService {

    public record Finding(String check, String reference, String detail) {
    }

    private final JdbcTemplate jdbc;
    private final LedgerIntegrityService ledgerIntegrity;
    private final ReconciliationRunRepository runs;
    private final AuditService audit;
    private final CurrentActor actor;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    public ReconciliationService(JdbcTemplate jdbc, LedgerIntegrityService ledgerIntegrity,
                                 ReconciliationRunRepository runs, AuditService audit, CurrentActor actor,
                                 ObjectMapper objectMapper, MeterRegistry meterRegistry, Clock clock) {
        this.jdbc = jdbc;
        this.ledgerIntegrity = ledgerIntegrity;
        this.runs = runs;
        this.audit = audit;
        this.actor = actor;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public ReconciliationRun run() {
        Instant started = clock.instant();
        List<Finding> findings = new ArrayList<>();
        ledgerIntegrity.verify().forEach(d -> findings.add(new Finding(d.check(), d.reference(), d.detail())));
        findings.addAll(capturedPaymentsWithoutMatchingJournal());
        findings.addAll(orphanCaptureJournals());
        findings.addAll(feeMismatches());
        findings.addAll(refundTotalsMismatch());
        findings.addAll(refundsWithoutJournal());

        String details;
        try {
            details = objectMapper.writeValueAsString(findings);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        ReconciliationRun run = runs.save(new ReconciliationRun(findings.size(), details, actor.name(), started,
                clock.instant()));
        meterRegistry.counter("reconciliation.runs", "status", run.getStatus()).increment();
        audit.record("RECONCILIATION_RUN", "RECONCILIATION_RUN", run.getId(), null,
                Map.of("status", run.getStatus(), "mismatches", findings.size()));
        return run;
    }

    private List<Finding> capturedPaymentsWithoutMatchingJournal() {
        return jdbc.query("""
                SELECT p.id, p.captured_amount_minor,
                       COALESCE(SUM(e.amount_minor) FILTER (WHERE e.direction = 'DEBIT'), 0) AS journal_total
                FROM payments p
                LEFT JOIN journal_entries j ON j.reference_type = 'PAYMENT_CAPTURE' AND j.reference_id = p.id::text
                LEFT JOIN ledger_entries e ON e.journal_id = j.id
                WHERE p.captured_amount_minor > 0
                GROUP BY p.id, p.captured_amount_minor
                HAVING p.captured_amount_minor <> COALESCE(SUM(e.amount_minor) FILTER (WHERE e.direction = 'DEBIT'), 0)
                """, (rs, i) -> new Finding("CAPTURE_NOT_IN_LEDGER", rs.getString(1),
                "captured=" + rs.getLong(2) + " journal=" + rs.getLong(3)));
    }

    private List<Finding> orphanCaptureJournals() {
        return jdbc.query("""
                SELECT j.id, j.reference_id
                FROM journal_entries j
                LEFT JOIN payments p ON p.id::text = j.reference_id
                WHERE j.reference_type = 'PAYMENT_CAPTURE' AND (p.id IS NULL OR p.captured_amount_minor = 0)
                """, (rs, i) -> new Finding("ORPHAN_CAPTURE_JOURNAL", rs.getString(1),
                "payment=" + rs.getString(2)));
    }

    private List<Finding> feeMismatches() {
        return jdbc.query("""
                SELECT p.id, p.fee_minor, COALESCE(SUM(e.amount_minor), 0) AS ledger_fee
                FROM payments p
                JOIN journal_entries j ON j.reference_type = 'PAYMENT_CAPTURE' AND j.reference_id = p.id::text
                LEFT JOIN ledger_entries e ON e.journal_id = j.id AND e.direction = 'CREDIT'
                     AND e.account_id IN (SELECT id FROM ledger_accounts WHERE account_type = 'PLATFORM_FEES')
                GROUP BY p.id, p.fee_minor
                HAVING p.fee_minor <> COALESCE(SUM(e.amount_minor), 0)
                """, (rs, i) -> new Finding("FEE_MISMATCH", rs.getString(1),
                "payment.fee=" + rs.getLong(2) + " ledger.fee=" + rs.getLong(3)));
    }

    private List<Finding> refundTotalsMismatch() {
        return jdbc.query("""
                SELECT p.id, p.refunded_amount_minor, COALESCE(SUM(r.amount_minor), 0) AS refunds_total
                FROM payments p
                LEFT JOIN refunds r ON r.payment_id = p.id AND r.status = 'SUCCEEDED'
                GROUP BY p.id, p.refunded_amount_minor
                HAVING p.refunded_amount_minor <> COALESCE(SUM(r.amount_minor), 0)
                """, (rs, i) -> new Finding("REFUND_TOTAL_MISMATCH", rs.getString(1),
                "payment.refunded=" + rs.getLong(2) + " refunds=" + rs.getLong(3)));
    }

    private List<Finding> refundsWithoutJournal() {
        return jdbc.query("""
                SELECT r.id, r.amount_minor
                FROM refunds r
                LEFT JOIN journal_entries j ON j.reference_type = 'REFUND' AND j.reference_id = r.id::text
                WHERE r.status = 'SUCCEEDED' AND j.id IS NULL
                """, (rs, i) -> new Finding("REFUND_NOT_IN_LEDGER", rs.getString(1), "amount=" + rs.getLong(2)));
    }
}
