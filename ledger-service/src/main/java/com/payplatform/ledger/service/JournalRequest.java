package com.payplatform.ledger.service;

import com.payplatform.core.money.Money;
import com.payplatform.ledger.domain.EntryDirection;

import java.util.List;

/**
 * A request to book a balanced journal. Validation happens on construction so an unbalanced or
 * mixed-currency journal can never reach the database.
 */
public record JournalRequest(String referenceType, String referenceId, String currency, String description,
                             List<Posting> postings) {

    public JournalRequest {
        if (referenceType == null || referenceType.isBlank() || referenceId == null || referenceId.isBlank()) {
            throw new IllegalArgumentException("Journal reference type and id are required");
        }
        currency = Money.normalizeCurrency(currency);
        postings = List.copyOf(postings);
        if (postings.size() < 2) {
            throw new IllegalArgumentException("A journal needs at least two postings");
        }
        long debits = 0;
        long credits = 0;
        for (Posting p : postings) {
            if (p.amountMinor() <= 0) {
                throw new IllegalArgumentException("Posting amounts must be positive");
            }
            if (!p.account().currency().equals(currency)) {
                throw new IllegalArgumentException("Posting currency " + p.account().currency()
                        + " does not match journal currency " + currency);
            }
            if (p.direction() == EntryDirection.DEBIT) {
                debits = Math.addExact(debits, p.amountMinor());
            } else {
                credits = Math.addExact(credits, p.amountMinor());
            }
        }
        if (debits != credits) {
            throw new IllegalArgumentException("Unbalanced journal: debits=" + debits + " credits=" + credits);
        }
    }

    public long totalMinor() {
        return postings.stream().filter(p -> p.direction() == EntryDirection.DEBIT)
                .mapToLong(Posting::amountMinor).sum();
    }
}
