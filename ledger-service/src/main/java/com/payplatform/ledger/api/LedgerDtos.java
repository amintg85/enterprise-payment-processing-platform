package com.payplatform.ledger.api;

import com.payplatform.ledger.domain.Account;
import com.payplatform.ledger.domain.AccountType;
import com.payplatform.ledger.domain.EntryDirection;
import com.payplatform.ledger.domain.LedgerEntry;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class LedgerDtos {

    private LedgerDtos() {
    }

    public record AccountResponse(UUID id, AccountType type, String ownerId, String currency, long balanceMinor,
                                  Instant updatedAt) {
        public static AccountResponse from(Account a) {
            return new AccountResponse(a.getId(), a.getType(), a.getOwnerId(), a.getCurrency(), a.getBalanceMinor(),
                    a.getUpdatedAt());
        }
    }

    public record EntryResponse(UUID id, UUID journalId, EntryDirection direction, long amountMinor,
                                long balanceAfterMinor, Instant createdAt) {
        public static EntryResponse from(LedgerEntry e) {
            return new EntryResponse(e.getId(), e.getJournalId(), e.getDirection(), e.getAmountMinor(),
                    e.getBalanceAfterMinor(), e.getCreatedAt());
        }
    }

    public record TopUpRequest(@Positive long amountMinor, @NotBlank @Size(min = 3, max = 3) String currency) {
    }

    public record TopUpResponse(String customerId, String currency, long balanceMinor) {
    }
}
