package com.payplatform.admin.api;

import com.payplatform.core.merchant.Merchant;
import com.payplatform.core.merchant.MerchantService;
import com.payplatform.core.merchant.MerchantStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/merchants")
@Tag(name = "Admin - Merchants", description = "Merchant onboarding and settings (admin only)")
public class AdminMerchantController {

    public record OnboardMerchantRequest(@NotBlank @Size(max = 200) String name,
                                         @Min(0) @Max(10000) int feeBps,
                                         @NotBlank @Pattern(regexp = "[a-zA-Z0-9._-]{3,100}") String username,
                                         @NotBlank @Size(min = 12, max = 128) String password) {
    }

    public record UpdateMerchantRequest(@Min(0) @Max(10000) Integer feeBps, MerchantStatus status) {
    }

    public record MerchantResponse(UUID id, String name, MerchantStatus status, int feeBps, Instant createdAt) {
        static MerchantResponse from(Merchant m) {
            return new MerchantResponse(m.getId(), m.getName(), m.getStatus(), m.getFeeBps(), m.getCreatedAt());
        }
    }

    private final MerchantService merchants;

    public AdminMerchantController(MerchantService merchants) {
        this.merchants = merchants;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Onboard a merchant and create its API user")
    public MerchantResponse onboard(@Valid @RequestBody OnboardMerchantRequest r) {
        return MerchantResponse.from(merchants.onboard(r.name(), r.feeBps(), r.username(), r.password()));
    }

    @GetMapping
    @Operation(summary = "List merchants")
    public List<MerchantResponse> list() {
        return merchants.list().stream().map(MerchantResponse::from).toList();
    }

    @GetMapping("/{merchantId}")
    @Operation(summary = "Get a merchant")
    public MerchantResponse get(@PathVariable UUID merchantId) {
        return MerchantResponse.from(merchants.get(merchantId));
    }

    @PatchMapping("/{merchantId}")
    @Operation(summary = "Change fee or status (evicts the merchant cache after commit)")
    public MerchantResponse update(@PathVariable UUID merchantId, @Valid @RequestBody UpdateMerchantRequest r) {
        return MerchantResponse.from(merchants.update(merchantId, r.feeBps(), r.status()));
    }
}
