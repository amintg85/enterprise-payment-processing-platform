package com.payplatform.ledger.persistence;

import com.payplatform.ledger.domain.JournalEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface JournalEntryRepository extends JpaRepository<JournalEntry, UUID> {

    Optional<JournalEntry> findByReferenceTypeAndReferenceId(String referenceType, String referenceId);

    boolean existsByReferenceTypeAndReferenceId(String referenceType, String referenceId);
}
