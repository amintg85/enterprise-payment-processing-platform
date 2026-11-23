package com.payplatform.refund.api;

import com.payplatform.core.idempotency.IdempotencyService;
import com.payplatform.core.security.CurrentActor;
import com.payplatform.payment.service.PaymentQueryService;
import com.payplatform.refund.domain.Refund;
import com.payplatform.refund.domain.RefundStatus;
import com.payplatform.refund.service.RefundService;
import com.payplatform.refund.service.RefundService.RefundCommand;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Refunds", description = "Full and partial refunds of captured payments")
public class RefundController {

    public record CreateRefundRequest(@Positive Long amountMinor, @Size(max = 200) String reason) {
    }

    public record RefundResponse(UUID id, UUID paymentId, UUID merchantId, long amountMinor, String currency,
                                 RefundStatus status, String reason, String failureMessage, Instant createdAt) {
        static RefundResponse from(Refund r) {
            return new RefundResponse(r.getId(), r.getPaymentId(), r.getMerchantId(), r.getAmountMinor(),
                    r.getCurrency(), r.getStatus(), r.getReason(), r.getFailureMessage(), r.getCreatedAt());
        }
    }

    private final RefundService refunds;
    private final PaymentQueryService payments;
    private final IdempotencyService idempotency;
    private final CurrentActor actor;

    public RefundController(RefundService refunds, PaymentQueryService payments, IdempotencyService idempotency,
                            CurrentActor actor) {
        this.refunds = refunds;
        this.payments = payments;
        this.idempotency = idempotency;
        this.actor = actor;
    }

    @PostMapping("/payments/{paymentId}/refunds")
    @Operation(summary = "Refund a captured payment; omit amountMinor for a full refund (requires Idempotency-Key)")
    public ResponseEntity<RefundResponse> create(@PathVariable UUID paymentId,
                                                 @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                 @Valid @RequestBody(required = false) CreateRefundRequest request) {
        UUID scope = actor.merchantScopeForRead(null);
        CreateRefundRequest body = request == null ? new CreateRefundRequest(null, null) : request;
        UUID merchantId = payments.get(paymentId, scope).getMerchantId();
        return idempotency.execute("refunds:" + merchantId, key, new Object[]{paymentId, body}, RefundResponse.class,
                () -> ResponseEntity.status(HttpStatus.CREATED).body(RefundResponse.from(refunds.refund(
                        new RefundCommand(paymentId, scope, body.amountMinor(), body.reason(), key)))));
    }

    @GetMapping("/payments/{paymentId}/refunds")
    @Operation(summary = "Refund history of a payment")
    public List<RefundResponse> list(@PathVariable UUID paymentId) {
        UUID scope = actor.merchantScopeForRead(null);
        payments.get(paymentId, scope);
        return refunds.forPayment(paymentId, scope).stream().map(RefundResponse::from).toList();
    }

    @GetMapping("/refunds/{refundId}")
    @Operation(summary = "Get a refund")
    public RefundResponse get(@PathVariable UUID refundId) {
        return RefundResponse.from(refunds.get(refundId, actor.merchantScopeForRead(null)));
    }
}
