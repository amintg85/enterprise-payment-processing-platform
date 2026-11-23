package com.payplatform.core.security;

import com.payplatform.core.error.PlatformException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Resolves the calling principal and the merchant scope it is allowed to act in.
 * Controllers resolve the scope and pass it explicitly to services, so services never read
 * the security context for authorization decisions.
 */
@Component
public class CurrentActor {

    public static final String SYSTEM = "system";

    public Optional<PlatformPrincipal> principal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof PlatformPrincipal p) {
            return Optional.of(p);
        }
        return Optional.empty();
    }

    public String name() {
        return principal().map(PlatformPrincipal::username).orElse(SYSTEM);
    }

    public boolean isAdmin() {
        return principal().map(p -> p.role() == Role.ADMIN).orElse(false);
    }

    /**
     * Merchant on whose behalf a write happens. Merchant callers always act for themselves and
     * may not name another merchant; admins must name the merchant explicitly.
     */
    public UUID merchantForWrite(UUID requestedMerchantId) {
        PlatformPrincipal p = principal().orElseThrow(() -> PlatformException.forbidden("Authentication required"));
        if (p.role() == Role.MERCHANT) {
            if (requestedMerchantId != null && !requestedMerchantId.equals(p.merchantId())) {
                throw PlatformException.forbidden("Merchants may only act on their own resources");
            }
            return p.merchantId();
        }
        if (requestedMerchantId == null) {
            throw PlatformException.badRequest("MERCHANT_ID_REQUIRED", "merchantId is required for admin requests");
        }
        return requestedMerchantId;
    }

    /**
     * Merchant filter for reads: a merchant caller is pinned to its own id; an admin may pass a
     * specific merchant or {@code null} for all merchants.
     */
    public UUID merchantScopeForRead(UUID requestedMerchantId) {
        PlatformPrincipal p = principal().orElseThrow(() -> PlatformException.forbidden("Authentication required"));
        if (p.role() == Role.MERCHANT) {
            if (requestedMerchantId != null && !requestedMerchantId.equals(p.merchantId())) {
                throw PlatformException.forbidden("Merchants may only read their own resources");
            }
            return p.merchantId();
        }
        return requestedMerchantId;
    }

    /**
     * Throws not-found (rather than forbidden, to avoid leaking existence) when a resource owned
     * by {@code ownerMerchantId} is outside the given scope.
     */
    public static void checkOwnership(UUID scope, UUID ownerMerchantId, String entity, Object id) {
        if (scope != null && !scope.equals(ownerMerchantId)) {
            throw PlatformException.notFound(entity, id);
        }
    }
}
