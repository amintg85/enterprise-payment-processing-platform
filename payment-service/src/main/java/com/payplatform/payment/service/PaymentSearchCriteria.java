package com.payplatform.payment.service;

import com.payplatform.payment.domain.Payment;
import com.payplatform.payment.domain.PaymentMethod;
import com.payplatform.payment.domain.PaymentStatus;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Optional filters for payment search; null fields are ignored.
 */
public record PaymentSearchCriteria(
        UUID merchantId,
        PaymentStatus status,
        PaymentMethod method,
        String customerId,
        UUID orderId,
        String currency,
        Instant createdFrom,
        Instant createdTo,
        Long minAmountMinor,
        Long maxAmountMinor) {

    public PaymentSearchCriteria withMerchant(UUID scopedMerchantId) {
        return new PaymentSearchCriteria(scopedMerchantId, status, method, customerId, orderId, currency, createdFrom,
                createdTo, minAmountMinor, maxAmountMinor);
    }

    public Specification<Payment> toSpecification() {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (merchantId != null) {
                predicates.add(cb.equal(root.get("merchantId"), merchantId));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (method != null) {
                predicates.add(cb.equal(root.get("method"), method));
            }
            if (customerId != null) {
                predicates.add(cb.equal(root.get("customerId"), customerId));
            }
            if (orderId != null) {
                predicates.add(cb.equal(root.get("orderId"), orderId));
            }
            if (currency != null) {
                predicates.add(cb.equal(root.get("currency"), currency.toUpperCase()));
            }
            if (createdFrom != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), createdFrom));
            }
            if (createdTo != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), createdTo));
            }
            if (minAmountMinor != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("amountMinor"), minAmountMinor));
            }
            if (maxAmountMinor != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("amountMinor"), maxAmountMinor));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
