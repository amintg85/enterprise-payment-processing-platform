package com.payplatform.admin.domain;

import com.payplatform.core.persistence.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "reconciliation_runs")
public class ReconciliationRun extends AssignedIdEntity {

    public static final String CLEAN = "CLEAN";
    public static final String MISMATCHES_FOUND = "MISMATCHES_FOUND";

    @Id
    private UUID id;

    @Column(nullable = false)
    private String status;

    @Column(name = "mismatch_count", nullable = false)
    private int mismatchCount;

    /** JSON array of findings. */
    @Column(nullable = false)
    private String details;

    @Column(name = "triggered_by", nullable = false)
    private String triggeredBy;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at", nullable = false)
    private Instant finishedAt;

    protected ReconciliationRun() {
    }

    public ReconciliationRun(int mismatchCount, String details, String triggeredBy, Instant startedAt, Instant finishedAt) {
        this.id = UUID.randomUUID();
        this.status = mismatchCount == 0 ? CLEAN : MISMATCHES_FOUND;
        this.mismatchCount = mismatchCount;
        this.details = details;
        this.triggeredBy = triggeredBy;
        this.startedAt = startedAt;
        this.finishedAt = finishedAt;
    }

    public UUID getId() {
        return id;
    }

    public String getStatus() {
        return status;
    }

    public int getMismatchCount() {
        return mismatchCount;
    }

    public String getDetails() {
        return details;
    }

    public String getTriggeredBy() {
        return triggeredBy;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }
}
