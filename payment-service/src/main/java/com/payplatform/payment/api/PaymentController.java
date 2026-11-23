package com.payplatform.payment.api;

import com.payplatform.core.idempotency.IdempotencyService;
import com.payplatform.core.money.Money;
import com.payplatform.core.security.CurrentActor;
import com.payplatform.core.web.PageResponse;
import com.payplatform.payment.api.PaymentDtos.AttemptResponse;
import com.payplatform.payment.api.PaymentDtos.CaptureRequest;
import com.payplatform.payment.api.PaymentDtos.CreatePaymentRequest;
import com.payplatform.payment.api.PaymentDtos.PaymentResponse;
import com.payplatform.payment.domain.CaptureMode;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.payment.domain.PaymentStatus;
import com.payplatform.payment.service.CreatePaymentCommand;
import com.payplatform.payment.service.PaymentQueryService;
import com.payplatform.payment.service.PaymentSearchCriteria;
import com.payplatform.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Payments", description = "Create, capture, void and inspect payments")
public class PaymentController {

    private final PaymentService payments;
    private final PaymentQueryService queries;
    private final IdempotencyService idempotency;
    private final CurrentActor actor;

    public PaymentController(PaymentService payments, PaymentQueryService queries, IdempotencyService idempotency,
                             CurrentActor actor) {
        this.payments = payments;
        this.queries = queries;
        this.idempotency = idempotency;
        this.actor = actor;
    }

    @PostMapping
    @Operation(summary = "Create and authorize a payment (requires Idempotency-Key)")
    public ResponseEntity<PaymentResponse> create(@RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                  @Valid @RequestBody CreatePaymentRequest request) {
        UUID merchantId = actor.merchantForWrite(request.merchantId());
        return idempotency.execute("payments:create:" + merchantId, key, request, PaymentResponse.class, () -> {
            CreatePaymentCommand command = new CreatePaymentCommand(merchantId, request.customerId(), request.orderId(),
                    request.amountMinor(), Money.normalizeCurrency(request.currency()), request.method(),
                    request.captureMode() == null ? CaptureMode.AUTOMATIC : request.captureMode(),
                    request.paymentToken(), key);
            return ResponseEntity.status(HttpStatus.CREATED).body(PaymentResponse.from(payments.create(command)));
        });
    }

    @GetMapping("/{paymentId}")
    @Operation(summary = "Get a payment")
    public PaymentResponse get(@PathVariable UUID paymentId) {
        return PaymentResponse.from(queries.get(paymentId, actor.merchantScopeForRead(null)));
    }

    @GetMapping("/{paymentId}/attempts")
    @Operation(summary = "Processor attempts made for a payment")
    public List<AttemptResponse> attempts(@PathVariable UUID paymentId) {
        return queries.attempts(paymentId, actor.merchantScopeForRead(null)).stream().map(AttemptResponse::from).toList();
    }

    @PostMapping("/{paymentId}/capture")
    @Operation(summary = "Capture an authorized payment, fully or partially")
    public PaymentResponse capture(@PathVariable UUID paymentId, @Valid @RequestBody(required = false) CaptureRequest request) {
        Long amount = request == null ? null : request.amountMinor();
        return PaymentResponse.from(payments.capture(paymentId, actor.merchantScopeForRead(null), amount));
    }

    @PostMapping("/{paymentId}/void")
    @Operation(summary = "Void an authorized payment")
    public PaymentResponse voidPayment(@PathVariable UUID paymentId) {
        return PaymentResponse.from(payments.voidPayment(paymentId, actor.merchantScopeForRead(null)));
    }

    @GetMapping
    @Operation(summary = "List the caller's payments with optional filters")
    public PageResponse<PaymentResponse> list(@RequestParam(required = false) UUID merchantId,
                                              @RequestParam(required = false) PaymentStatus status,
                                              @RequestParam(required = false) PaymentMethod method,
                                              @RequestParam(required = false) String customerId,
                                              @RequestParam(required = false)
                                              @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                              @RequestParam(required = false)
                                              @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        UUID scope = actor.merchantScopeForRead(merchantId);
        PaymentSearchCriteria criteria = new PaymentSearchCriteria(scope, status, method, customerId, null, null, from,
                to, null, null);
        return PageResponse.of(queries.search(criteria, PageRequest.of(page, Math.min(size, 100),
                Sort.by(Sort.Direction.DESC, "createdAt"))), PaymentResponse::from);
    }
}
