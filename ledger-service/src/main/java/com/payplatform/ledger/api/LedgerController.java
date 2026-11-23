package com.payplatform.ledger.api;

import com.payplatform.core.error.PlatformException;
import com.payplatform.core.security.CurrentActor;
import com.payplatform.core.web.PageResponse;
import com.payplatform.ledger.api.LedgerDtos.AccountResponse;
import com.payplatform.ledger.api.LedgerDtos.EntryResponse;
import com.payplatform.ledger.domain.Account;
import com.payplatform.ledger.domain.AccountType;
import com.payplatform.ledger.service.AccountQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ledger")
@Tag(name = "Ledger", description = "Account balances and ledger entries")
public class LedgerController {

    private final AccountQueryService accounts;
    private final CurrentActor actor;

    public LedgerController(AccountQueryService accounts, CurrentActor actor) {
        this.accounts = accounts;
        this.actor = actor;
    }

    @GetMapping("/balances")
    @Operation(summary = "Balances of a merchant, one account per currency")
    public List<AccountResponse> merchantBalances(@RequestParam(required = false) UUID merchantId) {
        UUID scope = actor.merchantForWrite(merchantId);
        return accounts.accountsOf(AccountType.MERCHANT, scope.toString()).stream().map(AccountResponse::from).toList();
    }

    @GetMapping("/accounts/{accountId}")
    @Operation(summary = "Get a ledger account")
    public AccountResponse account(@PathVariable UUID accountId) {
        return AccountResponse.from(authorize(accountId));
    }

    @GetMapping("/accounts/{accountId}/entries")
    @Operation(summary = "Ledger entries of an account, newest first")
    public PageResponse<EntryResponse> entries(@PathVariable UUID accountId,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "50") int size) {
        authorize(accountId);
        return PageResponse.of(accounts.entries(accountId, PageRequest.of(page, Math.min(size, 200))),
                EntryResponse::from);
    }

    private Account authorize(UUID accountId) {
        Account account = accounts.get(accountId);
        if (actor.isAdmin()) {
            return account;
        }
        UUID merchantId = actor.merchantScopeForRead(null);
        boolean owned = account.getType() == AccountType.MERCHANT && account.getOwnerId().equals(merchantId.toString());
        if (!owned) {
            // Same response as a missing account so that ids of other parties' accounts are not confirmed.
            throw PlatformException.notFound("Account", accountId);
        }
        return account;
    }
}
