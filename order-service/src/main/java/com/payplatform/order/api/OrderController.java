package com.payplatform.order.api;

import com.payplatform.core.idempotency.IdempotencyService;
import com.payplatform.core.security.CurrentActor;
import com.payplatform.core.web.PageResponse;
import com.payplatform.order.api.OrderDtos.AddItemRequest;
import com.payplatform.order.api.OrderDtos.ApplyCouponRequest;
import com.payplatform.order.api.OrderDtos.CheckoutRequest;
import com.payplatform.order.api.OrderDtos.CreateOrderRequest;
import com.payplatform.order.service.CheckoutService;
import com.payplatform.order.service.CheckoutService.CheckoutCommand;
import com.payplatform.order.service.OrderService;
import com.payplatform.order.service.OrderView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders")
@Tag(name = "Orders & Checkout", description = "Cart-style orders, coupons, tax and checkout")
public class OrderController {

    private final OrderService orders;
    private final CheckoutService checkout;
    private final IdempotencyService idempotency;
    private final CurrentActor actor;

    public OrderController(OrderService orders, CheckoutService checkout, IdempotencyService idempotency,
                           CurrentActor actor) {
        this.orders = orders;
        this.checkout = checkout;
        this.idempotency = idempotency;
        this.actor = actor;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create an empty order")
    public OrderView create(@Valid @RequestBody CreateOrderRequest request) {
        UUID merchantId = actor.merchantForWrite(request.merchantId());
        return orders.create(merchantId, request.customerId(), request.currency(), request.taxRegion());
    }

    @GetMapping("/{orderId}")
    @Operation(summary = "Get an order with items and totals")
    public OrderView get(@PathVariable UUID orderId) {
        return orders.get(orderId, actor.merchantScopeForRead(null));
    }

    @GetMapping
    @Operation(summary = "List orders of a merchant, newest first")
    public PageResponse<OrderView> list(@RequestParam(required = false) UUID merchantId,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        UUID scope = actor.merchantForWrite(merchantId);
        return PageResponse.of(orders.list(scope, PageRequest.of(page, Math.min(size, 100))), v -> v);
    }

    @PostMapping("/{orderId}/items")
    @Operation(summary = "Add a product (increments quantity if already present)")
    public OrderView addItem(@PathVariable UUID orderId, @Valid @RequestBody AddItemRequest request) {
        return orders.addItem(orderId, actor.merchantScopeForRead(null), request.productId(), request.quantity());
    }

    @DeleteMapping("/{orderId}/items/{itemId}")
    @Operation(summary = "Remove an item")
    public OrderView removeItem(@PathVariable UUID orderId, @PathVariable UUID itemId) {
        return orders.removeItem(orderId, actor.merchantScopeForRead(null), itemId);
    }

    @PutMapping("/{orderId}/coupon")
    @Operation(summary = "Apply a coupon code")
    public OrderView applyCoupon(@PathVariable UUID orderId, @Valid @RequestBody ApplyCouponRequest request) {
        return orders.applyCoupon(orderId, actor.merchantScopeForRead(null), request.code());
    }

    @DeleteMapping("/{orderId}/coupon")
    @Operation(summary = "Remove the coupon")
    public OrderView removeCoupon(@PathVariable UUID orderId) {
        return orders.removeCoupon(orderId, actor.merchantScopeForRead(null));
    }

    @PostMapping("/{orderId}/checkout")
    @Operation(summary = "Reserve stock, take payment and complete the order (requires Idempotency-Key)")
    public ResponseEntity<OrderView> checkout(@PathVariable UUID orderId,
                                              @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                              @Valid @RequestBody CheckoutRequest request) {
        UUID scope = actor.merchantScopeForRead(null);
        // Authorize before touching the idempotency store: a stored response must never be replayed
        // to a caller who cannot see the order.
        UUID merchantId = orders.get(orderId, scope).merchantId();
        String idempotencyScope = "orders:checkout:" + merchantId + ":" + orderId;
        return idempotency.execute(idempotencyScope, key, request, OrderView.class, () -> ResponseEntity.ok(
                checkout.checkout(orderId, scope, new CheckoutCommand(request.paymentMethod(), request.paymentToken(),
                        request.expectedTotalMinor()))));
    }
}
