package com.payplatform.core.persistence;

import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.util.UUID;

/**
 * Base class for entities whose UUID is assigned by the application at construction time.
 *
 * <p>Without this, Spring Data's {@code save()} sees a non-null id, assumes the entity is detached
 * and calls {@code merge()}, which issues an extra SELECT before every insert and, for versioned
 * entities, can fail with an optimistic-lock error on Hibernate 6.6+. Tracking "newness"
 * explicitly makes {@code save()} call {@code persist()} for new instances.
 */
@MappedSuperclass
public abstract class AssignedIdEntity implements Persistable<UUID> {

    @Transient
    private boolean newEntity = true;

    @Override
    public boolean isNew() {
        return newEntity;
    }

    @PostLoad
    @PostPersist
    void markPersisted() {
        this.newEntity = false;
    }
}
