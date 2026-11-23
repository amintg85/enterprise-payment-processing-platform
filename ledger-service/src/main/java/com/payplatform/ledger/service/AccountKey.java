package com.payplatform.ledger.service;

import com.payplatform.core.money.Money;
import com.payplatform.ledger.domain.AccountType;

import java.util.Objects;
import java.util.UUID;

/**
 * Natural key of a ledger account: (type, owner, currency).
 */
public record AccountKey(AccountType type, String ownerId, String currency) {

    public static final String PLATFORM_OWNER = "platform";

    public AccountKey {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(ownerId, "ownerId");
        currency = Money.normalizeCurrency(currency);
    }

    public static AccountKey merchant(UUID merchantId, String currency) {
        return new AccountKey(AccountType.MERCHANT, merchantId.toString(), currency);
    }

    public static AccountKey customerWallet(String customerId, String currency) {
        return new AccountKey(AccountType.CUSTOMER_WALLET, customerId, currency);
    }

    public static AccountKey clearing(String currency) {
        return new AccountKey(AccountType.PLATFORM_CLEARING, PLATFORM_OWNER, currency);
    }

    public static AccountKey fees(String currency) {
        return new AccountKey(AccountType.PLATFORM_FEES, PLATFORM_OWNER, currency);
    }
}
