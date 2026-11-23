package com.payplatform.admin.api;

import com.payplatform.core.web.PageResponse;
import com.payplatform.ledger.api.LedgerDtos.EntryResponse;
import com.payplatform.ledger.persistence.JournalEntryRepository;
import com.payplatform.ledger.persistence.LedgerEntryRepository;
import com.payplatform.ledger.service.ReferenceTypes;
import com.payplatform.payment.api.PaymentDtos.AttemptResponse;
import com.payplatform.payment.api.PaymentDtos.PaymentResponse;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.payment.domain.PaymentStatus;
import com.payplatform.payment.service.PaymentQueryService;
import com.payplatform.payment.service.PaymentSearchCriteria;
import com.payplatform.refund.domain.Refund;
import com.payplatform.refund.domain.RefundStatus;
import com.payplatform.refund.service.RefundService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/payments")
@Tag(name = "Admin - Payments", description = "Cross-merchant payment search and transaction history (admin only)")
public class AdminPaymentController {

    public record RefundSummary(UUID id, long amountMinor, RefundStatus status, Instant createdAt) {
        static RefundSummary from(Refund r) {
            return new RefundSummary(r.getId(), r.getAmountMinor(), r.getStatus(), r.getCreatedAt());
        }
    }

    public record PaymentDetail(PaymentResponse payment, List<AttemptResponse> attempts, List<RefundSummary> refunds,
                                List<EntryResponse> captureLedgerEntries) {
    }

    private final PaymentQueryService payments;
    private final RefundService refunds;
    private final JournalEntryRepository journals;
    private final LedgerEntryRepository entries;

    public AdminPaymentController(PaymentQueryService payments, RefundService refunds, JournalEntryRepository journals,
                                  LedgerEntryRepository entries) {
        this.payments = payments;
        this.refunds = refunds;
        this.journals = journals;
        this.entries = entries;
    }

    @GetMapping
    @Operation(summary = "Search payments across merchants")
    public PageResponse<PaymentResponse> search(@RequestParam(required = false) UUID merchantId,
                                                @RequestParam(required = false) PaymentStatus status,
                                                @RequestParam(required = false) PaymentMethod method,
                                                @RequestParam(required = false) String customerId,
                                                @RequestParam(required = false) UUID orderId,
                                                @RequestParam(required = false) String currency,
                                                @RequestParam(required = false)
                                                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                                @RequestParam(required = false)
                                                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                                @RequestParam(required = false) Long minAmountMinor,
                                                @RequestParam(required = false) Long maxAmountMinor,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "50") int size,
                                                @RequestParam(defaultValue = "createdAt") String sort,
                                                @RequestParam(defaultValue = "DESC") Sort.Direction direction) {
        if (!List.of("createdAt", "amountMinor", "updatedAt").contains(sort)) {
            throw new IllegalArgumentException("Unsupported sort field: " + sort);
        }
        PaymentSearchCriteria criteria = new PaymentSearchCriteria(merchantId, status, method, customerId, orderId,
                currency, from, to, minAmountMinor, maxAmountMinor);
        return PageResponse.of(payments.search(criteria, PageRequest.of(page, Math.min(size, 200),
                Sort.by(direction, sort))), PaymentResponse::from);
    }

    @GetMapping("/{paymentId}")
    @Transactional(readOnly = true)
    @Operation(summary = "Payment with attempts, refunds and capture ledger entries")
    public PaymentDetail detail(@PathVariable UUID paymentId) {
        PaymentResponse payment = PaymentResponse.from(payments.get(paymentId, null));
        List<AttemptResponse> attempts = payments.attempts(paymentId, null).stream().map(AttemptResponse::from).toList();
        List<RefundSummary> refundList = refunds.forPayment(paymentId, null).stream().map(RefundSummary::from).toList();
        List<EntryResponse> ledger = journals.findByReferenceTypeAndReferenceId(ReferenceTypes.PAYMENT_CAPTURE,
                        paymentId.toString())
                .map(j -> entries.findByJournalId(j.getId()).stream().map(EntryResponse::from).toList())
                .orElse(List.of());
        return new PaymentDetail(payment, attempts, refundList, ledger);
    }
}
