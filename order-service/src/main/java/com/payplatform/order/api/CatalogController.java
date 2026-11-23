package com.payplatform.order.api;

import com.payplatform.core.security.CurrentActor;
import com.payplatform.core.web.PageResponse;
import com.payplatform.order.api.OrderDtos.CouponResponse;
import com.payplatform.order.api.OrderDtos.CreateCouponRequest;
import com.payplatform.order.api.OrderDtos.CreateProductRequest;
import com.payplatform.order.api.OrderDtos.ProductResponse;
import com.payplatform.order.api.OrderDtos.StockAdjustmentRequest;
import com.payplatform.order.api.OrderDtos.UpdateProductRequest;
import com.payplatform.order.service.CatalogService;
import com.payplatform.order.service.CouponService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Catalog", description = "Products and coupons")
public class CatalogController {

    private final CatalogService catalog;
    private final CouponService coupons;
    private final CurrentActor actor;

    public CatalogController(CatalogService catalog, CouponService coupons, CurrentActor actor) {
        this.catalog = catalog;
        this.coupons = coupons;
        this.actor = actor;
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a product")
    public ProductResponse createProduct(@Valid @RequestBody CreateProductRequest r) {
        UUID merchantId = actor.merchantForWrite(r.merchantId());
        return ProductResponse.from(catalog.create(merchantId, r.sku(), r.name(), r.unitPriceMinor(), r.currency(),
                r.taxCategory(), r.stockQuantity()));
    }

    @GetMapping("/products")
    @Operation(summary = "List a merchant's products")
    public PageResponse<ProductResponse> listProducts(@RequestParam(required = false) UUID merchantId,
                                                      @RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "50") int size) {
        UUID scope = actor.merchantForWrite(merchantId);
        return PageResponse.of(catalog.list(scope, PageRequest.of(page, Math.min(size, 200), Sort.by("sku"))),
                ProductResponse::from);
    }

    @GetMapping("/products/{productId}")
    @Operation(summary = "Get a product including current stock")
    public ProductResponse getProduct(@PathVariable UUID productId) {
        return ProductResponse.from(catalog.get(productId, actor.merchantScopeForRead(null)));
    }

    @PatchMapping("/products/{productId}")
    @Operation(summary = "Update product details (evicts the product cache after commit)")
    public ProductResponse updateProduct(@PathVariable UUID productId, @Valid @RequestBody UpdateProductRequest r) {
        return ProductResponse.from(catalog.update(productId, actor.merchantScopeForRead(null), r.name(),
                r.unitPriceMinor(), r.taxCategory(), r.active()));
    }

    @PostMapping("/products/{productId}/stock-adjustments")
    @Operation(summary = "Adjust stock by a positive or negative delta")
    public ProductResponse adjustStock(@PathVariable UUID productId, @RequestBody StockAdjustmentRequest r) {
        return ProductResponse.from(catalog.adjustStock(productId, actor.merchantScopeForRead(null), r.delta()));
    }

    @PostMapping("/coupons")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a coupon")
    public CouponResponse createCoupon(@Valid @RequestBody CreateCouponRequest r) {
        UUID merchantId = actor.merchantForWrite(r.merchantId());
        return CouponResponse.from(coupons.create(merchantId, r.code(), r.discountType(), r.discountValue(),
                r.currency(), r.minOrderMinor(), r.maxRedemptions(), r.validFrom(), r.validUntil()));
    }

    @GetMapping("/coupons")
    @Operation(summary = "List a merchant's coupons")
    public List<CouponResponse> listCoupons(@RequestParam(required = false) UUID merchantId) {
        return coupons.list(actor.merchantForWrite(merchantId)).stream().map(CouponResponse::from).toList();
    }

    @PostMapping("/coupons/{couponId}/deactivate")
    @Operation(summary = "Deactivate a coupon")
    public CouponResponse deactivate(@PathVariable UUID couponId) {
        return CouponResponse.from(coupons.deactivate(couponId, actor.merchantScopeForRead(null)));
    }
}
