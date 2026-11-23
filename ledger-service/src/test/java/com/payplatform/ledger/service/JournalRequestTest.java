package com.payplatform.ledger.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JournalRequestTest {

    private final AccountKey merchant = AccountKey.merchant(UUID.randomUUID(), "USD");

    @Test
    void acceptsBalancedJournalWithMultipleCredits() {
        JournalRequest journal = new JournalRequest("PAYMENT_CAPTURE", "p1", "usd", "capture", List.of(
                Posting.debit(AccountKey.clearing("USD"), 1000),
                Posting.credit(merchant, 971),
                Posting.credit(AccountKey.fees("USD"), 29)));
        assertThat(journal.currency()).isEqualTo("USD");
        assertThat(journal.totalMinor()).isEqualTo(1000);
    }

    @Test
    void rejectsUnbalancedJournal() {
        assertThatThrownBy(() -> new JournalRequest("X", "1", "USD", null, List.of(
                Posting.debit(AccountKey.clearing("USD"), 1000),
                Posting.credit(merchant, 999))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Unbalanced");
    }

    @Test
    void rejectsMixedCurrencies() {
        assertThatThrownBy(() -> new JournalRequest("X", "1", "USD", null, List.of(
                Posting.debit(AccountKey.clearing("EUR"), 10),
                Posting.credit(merchant, 10))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("currency");
    }

    @Test
    void rejectsSinglePostingAndNonPositiveAmounts() {
        assertThatThrownBy(() -> new JournalRequest("X", "1", "USD", null, List.of(Posting.credit(merchant, 10))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JournalRequest("X", "1", "USD", null, List.of(
                Posting.debit(AccountKey.clearing("USD"), 0), Posting.credit(merchant, 0))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("positive");
    }

    @Test
    void requiresReference() {
        assertThatThrownBy(() -> new JournalRequest("X", " ", "USD", null, List.of(
                Posting.debit(AccountKey.clearing("USD"), 1), Posting.credit(merchant, 1))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
