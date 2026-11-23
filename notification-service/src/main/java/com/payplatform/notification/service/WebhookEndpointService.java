package com.payplatform.notification.service;

import com.payplatform.core.audit.AuditService;
import com.payplatform.core.error.PlatformException;
import com.payplatform.core.events.EventTypes;
import com.payplatform.core.security.CurrentActor;
import com.payplatform.notification.domain.DeliveryStatus;
import com.payplatform.notification.domain.WebhookDelivery;
import com.payplatform.notification.domain.WebhookEndpoint;
import com.payplatform.notification.persistence.WebhookDeliveryRepository;
import com.payplatform.notification.persistence.WebhookEndpointRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class WebhookEndpointService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final WebhookEndpointRepository endpoints;
    private final WebhookDeliveryRepository deliveries;
    private final WebhookUrlValidator urlValidator;
    private final AuditService audit;
    private final Clock clock;

    public WebhookEndpointService(WebhookEndpointRepository endpoints, WebhookDeliveryRepository deliveries,
                                  WebhookUrlValidator urlValidator, AuditService audit, Clock clock) {
        this.endpoints = endpoints;
        this.deliveries = deliveries;
        this.urlValidator = urlValidator;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public WebhookEndpoint register(UUID merchantId, String url, List<String> eventTypes) {
        urlValidator.validate(url);
        if (eventTypes != null) {
            List<String> unknown = eventTypes.stream().filter(t -> !EventTypes.ALL.contains(t)).toList();
            if (!unknown.isEmpty()) {
                throw PlatformException.badRequest("INVALID_EVENT_TYPE", "Unknown event type(s): " + unknown
                        + "; supported: " + new java.util.TreeSet<>(EventTypes.ALL));
            }
        }
        WebhookEndpoint endpoint = endpoints.save(new WebhookEndpoint(merchantId, url, newSecret(), eventTypes,
                clock.instant()));
        audit.record("WEBHOOK_ENDPOINT_REGISTERED", "WEBHOOK_ENDPOINT", endpoint.getId(), merchantId,
                Map.of("url", url, "eventTypes", endpoint.eventTypeList()));
        return endpoint;
    }

    @Transactional
    public WebhookEndpoint deactivate(UUID endpointId, UUID merchantScope) {
        WebhookEndpoint endpoint = endpoints.findById(endpointId)
                .orElseThrow(() -> PlatformException.notFound("Webhook endpoint", endpointId));
        CurrentActor.checkOwnership(merchantScope, endpoint.getMerchantId(), "Webhook endpoint", endpointId);
        endpoint.deactivate(clock.instant());
        audit.record("WEBHOOK_ENDPOINT_DEACTIVATED", "WEBHOOK_ENDPOINT", endpointId, endpoint.getMerchantId(), Map.of());
        return endpoint;
    }

    @Transactional(readOnly = true)
    public List<WebhookEndpoint> list(UUID merchantId) {
        return endpoints.findByMerchantIdOrderByCreatedAtAsc(merchantId);
    }

    @Transactional(readOnly = true)
    public Page<WebhookDelivery> deliveries(UUID merchantId, DeliveryStatus status, Pageable pageable) {
        return status == null
                ? deliveries.findByMerchantIdOrderByCreatedAtDesc(merchantId, pageable)
                : deliveries.findByMerchantIdAndStatusOrderByCreatedAtDesc(merchantId, status, pageable);
    }

    @Transactional
    public WebhookDelivery retry(UUID deliveryId, UUID merchantScope) {
        WebhookDelivery delivery = deliveries.findById(deliveryId)
                .orElseThrow(() -> PlatformException.notFound("Webhook delivery", deliveryId));
        CurrentActor.checkOwnership(merchantScope, delivery.getMerchantId(), "Webhook delivery", deliveryId);
        delivery.scheduleManualRetry(clock.instant());
        audit.record("WEBHOOK_DELIVERY_RETRIED", "WEBHOOK_DELIVERY", deliveryId, delivery.getMerchantId(), Map.of());
        return delivery;
    }

    private static String newSecret() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return "whsec_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
