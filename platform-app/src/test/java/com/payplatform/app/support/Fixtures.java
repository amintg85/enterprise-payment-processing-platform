package com.payplatform.app.support;

import com.payplatform.core.merchant.Merchant;
import com.payplatform.core.merchant.MerchantService;
import com.payplatform.core.money.Money;
import com.payplatform.ledger.service.AccountKey;
import com.payplatform.ledger.service.AccountQueryService;
import com.payplatform.ledger.service.WalletService;
import com.payplatform.order.domain.CouponType;
import com.payplatform.order.domain.TaxCategory;
import com.payplatform.order.service.CatalogService;
import com.payplatform.order.service.CouponService;
import org.springframework.context.ApplicationContext;

import java.util.UUID;

/**
 * Creates isolated test data through the application's own services.
 */
public class Fixtures {

    public record MerchantCredentials(UUID id, String username, String password) {
    }

    private final ApplicationContext context;

    Fixtures(ApplicationContext context) {
        this.context = context;
    }

    public MerchantCredentials merchant(int feeBps) {
        String username = "merchant-" + UUID.randomUUID().toString().substring(0, 8);
        String password = "pw-" + UUID.randomUUID();
        Merchant merchant = context.getBean(MerchantService.class).onboard("Merchant " + username, feeBps, username,
                password);
        return new MerchantCredentials(merchant.getId(), username, password);
    }

    public UUID product(UUID merchantId, String sku, long unitPriceMinor, TaxCategory category, int stock) {
        return context.getBean(CatalogService.class)
                .create(merchantId, sku, "Product " + sku, unitPriceMinor, "USD", category, stock).getId();
    }

    public UUID coupon(UUID merchantId, String code, CouponType type, long value, long minOrderMinor,
                       Integer maxRedemptions) {
        return context.getBean(CouponService.class).create(merchantId, code, type, value,
                type == CouponType.FIXED_AMOUNT ? "USD" : null, minOrderMinor, maxRedemptions, null, null).getId();
    }

    public String customer() {
        return "cus_" + UUID.randomUUID().toString().substring(0, 12);
    }

    public void topUpWallet(String customerId, long amountMinor) {
        context.getBean(WalletService.class).topUp(customerId, Money.of(amountMinor, "USD"), "fixture:" + UUID.randomUUID());
    }

    public long balance(AccountKey key) {
        return context.getBean(AccountQueryService.class).balanceOf(key);
    }
}
