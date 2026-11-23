package com.payplatform.order.api;

import com.payplatform.order.api.OrderDtos.TaxRateRequest;
import com.payplatform.order.api.OrderDtos.TaxRateResponse;
import com.payplatform.order.service.TaxService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/tax-rates")
@Tag(name = "Admin - Tax rates", description = "Sales tax configuration (admin only)")
public class AdminTaxRateController {

    private final TaxService taxes;

    public AdminTaxRateController(TaxService taxes) {
        this.taxes = taxes;
    }

    @GetMapping
    @Operation(summary = "List all configured tax rates")
    public List<TaxRateResponse> list() {
        return taxes.all().stream().map(TaxRateResponse::from).toList();
    }

    @PutMapping
    @Operation(summary = "Create or update a tax rate (evicts the region's cached rates after commit)")
    public TaxRateResponse upsert(@Valid @RequestBody TaxRateRequest request) {
        return TaxRateResponse.from(taxes.upsert(request.region().trim().toUpperCase(), request.taxCategory(),
                request.rateBps()));
    }
}
