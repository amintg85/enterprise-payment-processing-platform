package com.payplatform.notification.api;

import com.payplatform.core.security.CurrentActor;
import com.payplatform.core.web.PageResponse;
import com.payplatform.notification.domain.DeliveryStatus;
import com.payplatform.notification.domain.WebhookDelivery;
import com.payplatform.notification.domain.WebhookEndpoint;
import com.payplatform.notification.service.WebhookEndpointService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/webhooks")
@Tag(name = "Webhooks", description = "Webhook endpoints and delivery history")
public class WebhookController {

    public record RegisterEndpointRequest(UUID merchantId,
                                          @NotBlank @Size(max = 2000) String url,
                                          List<@NotBlank String> eventTypes) {
    }

    /** Returned only on registration: the signing secret is never shown again. */
    public record RegisteredEndpointResponse(UUID id, String url, List<String> eventTypes, String signingSecret) {
    }

    public record EndpointResponse(UUID id, UUID merchantId, String url, List<String> eventTypes, boolean active,
                                   Instant createdAt) {
        static EndpointResponse from(WebhookEndpoint e) {
            return new EndpointResponse(e.getId(), e.getMerchantId(), e.getUrl(), e.eventTypeList(), e.isActive(),
                    e.getCreatedAt());
        }
    }

    public record DeliveryResponse(UUID id, UUID endpointId, UUID eventId, String eventType, DeliveryStatus status,
                                   int attemptCount, Instant nextAttemptAt, Integer lastStatusCode, String lastError,
                                   Instant deliveredAt, Instant createdAt) {
        static DeliveryResponse from(WebhookDelivery d) {
            return new DeliveryResponse(d.getId(), d.getEndpointId(), d.getEventId(), d.getEventType(), d.getStatus(),
                    d.getAttemptCount(), d.getNextAttemptAt(), d.getLastStatusCode(), d.getLastError(),
                    d.getDeliveredAt(), d.getCreatedAt());
        }
    }

    private final WebhookEndpointService service;
    private final CurrentActor actor;

    public WebhookController(WebhookEndpointService service, CurrentActor actor) {
        this.service = service;
        this.actor = actor;
    }

    @PostMapping("/endpoints")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register a webhook endpoint; the response contains the signing secret once")
    public RegisteredEndpointResponse register(@Valid @RequestBody RegisterEndpointRequest request) {
        UUID merchantId = actor.merchantForWrite(request.merchantId());
        WebhookEndpoint endpoint = service.register(merchantId, request.url(), request.eventTypes());
        return new RegisteredEndpointResponse(endpoint.getId(), endpoint.getUrl(), endpoint.eventTypeList(),
                endpoint.getSecret());
    }

    @GetMapping("/endpoints")
    @Operation(summary = "List webhook endpoints")
    public List<EndpointResponse> list(@RequestParam(required = false) UUID merchantId) {
        return service.list(actor.merchantForWrite(merchantId)).stream().map(EndpointResponse::from).toList();
    }

    @PostMapping("/endpoints/{endpointId}/deactivate")
    @Operation(summary = "Disable a webhook endpoint; its pending deliveries are marked DEAD when next due")
    public EndpointResponse deactivate(@PathVariable UUID endpointId) {
        return EndpointResponse.from(service.deactivate(endpointId, actor.merchantScopeForRead(null)));
    }

    @GetMapping("/deliveries")
    @Operation(summary = "Webhook delivery history, newest first")
    public PageResponse<DeliveryResponse> deliveries(@RequestParam(required = false) UUID merchantId,
                                                     @RequestParam(required = false) DeliveryStatus status,
                                                     @RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "50") int size) {
        UUID scope = actor.merchantForWrite(merchantId);
        return PageResponse.of(service.deliveries(scope, status, PageRequest.of(page, Math.min(size, 200))),
                DeliveryResponse::from);
    }

    @PostMapping("/deliveries/{deliveryId}/retry")
    @Operation(summary = "Manually re-queue a DEAD delivery")
    public DeliveryResponse retry(@PathVariable UUID deliveryId) {
        return DeliveryResponse.from(service.retry(deliveryId, actor.merchantScopeForRead(null)));
    }
}
