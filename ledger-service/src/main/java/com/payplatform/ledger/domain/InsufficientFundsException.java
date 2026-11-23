package com.payplatform.ledger.domain;

import com.payplatform.core.error.PlatformException;
import org.springframework.http.HttpStatus;

import java.util.UUID;

public class InsufficientFundsException extends PlatformException {

    public InsufficientFundsException(UUID accountId, long balanceMinor, long requestedMinor) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_FUNDS",
                "Account " + accountId + " has balance " + balanceMinor + " but " + requestedMinor + " was requested");
    }
}
