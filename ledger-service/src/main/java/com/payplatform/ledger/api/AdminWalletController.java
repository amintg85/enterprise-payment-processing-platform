package com.payplatform.ledger.api;

import com.payplatform.core.idempotency.IdempotencyService;
import com.payplatform.core.money.Money;
import com.payplatform.core.support.Hashing;
import com.payplatform.ledger.api.LedgerDtos.AccountResponse;
import com.payplatform.ledger.api.LedgerDtos.TopUpRequest;
import com.payplatform.ledger.api.LedgerDtos.TopUpResponse;
import com.payplatform.ledger.domain.AccountType;
import com.payplatform.ledger.service.AccountQueryService;
import com.payplatform.ledger.service.WalletService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/wallets")
@Tag(name = "Admin - Wallets", description = "Customer wallet funding (admin only)")
public class AdminWalletController {

    static final String CUSTOMER_ID_PATTERN = "[A-Za-z0-9_.:-]{1,100}";

    private final WalletService wallets;
    private final AccountQueryService accounts;
    private final IdempotencyService idempotency;

    public AdminWalletController(WalletService wallets, AccountQueryService accounts, IdempotencyService idempotency) {
        this.wallets = wallets;
        this.accounts = accounts;
        this.idempotency = idempotency;
    }

    @PostMapping("/{customerId}/top-ups")
    @Operation(summary = "Credit a customer wallet (idempotent)")
    public ResponseEntity<TopUpResponse> topUp(@PathVariable @Pattern(regexp = CUSTOMER_ID_PATTERN) String customerId,
                                               @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                               @Valid @RequestBody TopUpRequest request) {
        return idempotency.execute("wallet-top-up:" + customerId, key, request, TopUpResponse.class, () -> {
            Money amount = Money.of(request.amountMinor(), request.currency());
            // Fixed-length journal reference regardless of customer id and key length.
            String reference = Hashing.sha256Hex(customerId + ":" + key);
            long balance = wallets.topUp(customerId, amount, reference);
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(new TopUpResponse(customerId, amount.currency(), balance));
        });
    }

    @GetMapping("/{customerId}")
    @Operation(summary = "Wallet balances of a customer")
    public List<AccountResponse> balances(@PathVariable @Pattern(regexp = CUSTOMER_ID_PATTERN) String customerId) {
        return accounts.accountsOf(AccountType.CUSTOMER_WALLET, customerId).stream().map(AccountResponse::from).toList();
    }
}
