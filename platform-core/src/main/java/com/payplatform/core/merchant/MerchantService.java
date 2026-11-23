package com.payplatform.core.merchant;

import com.payplatform.core.audit.AuditService;
import com.payplatform.core.error.PlatformException;
import com.payplatform.core.security.PlatformUser;
import com.payplatform.core.security.PlatformUserRepository;
import com.payplatform.core.security.Role;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class MerchantService {

    private final MerchantRepository merchants;
    private final PlatformUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;
    private final Clock clock;

    public MerchantService(MerchantRepository merchants, PlatformUserRepository users, PasswordEncoder passwordEncoder,
                           AuditService audit, Clock clock) {
        this.merchants = merchants;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Onboards a merchant together with its API user.
     */
    @Transactional
    public Merchant onboard(String name, int feeBps, String username, String rawPassword) {
        if (users.existsByUsername(username)) {
            throw PlatformException.conflict("USERNAME_TAKEN", "Username " + username + " is already in use");
        }
        Merchant merchant = merchants.save(new Merchant(name, feeBps, clock.instant()));
        users.save(new PlatformUser(username, passwordEncoder.encode(rawPassword), Role.MERCHANT, merchant.getId(),
                clock.instant()));
        audit.record("MERCHANT_ONBOARDED", "MERCHANT", merchant.getId(), merchant.getId(),
                Map.of("name", name, "feeBps", feeBps, "username", username));
        return merchant;
    }

    @Transactional
    @CacheEvict(cacheNames = MerchantDirectory.CACHE, key = "#merchantId")
    public Merchant update(UUID merchantId, Integer feeBps, MerchantStatus status) {
        Merchant merchant = merchants.findById(merchantId)
                .orElseThrow(() -> PlatformException.notFound("Merchant", merchantId));
        Map<String, Object> changes = new HashMap<>();
        if (feeBps != null) {
            changes.put("feeBps", Map.of("from", merchant.getFeeBps(), "to", feeBps));
        }
        if (status != null) {
            changes.put("status", Map.of("from", merchant.getStatus(), "to", status));
        }
        merchant.update(feeBps, status, clock.instant());
        audit.record("MERCHANT_UPDATED", "MERCHANT", merchantId, merchantId, changes);
        return merchant;
    }

    @Transactional(readOnly = true)
    public Merchant get(UUID merchantId) {
        return merchants.findById(merchantId).orElseThrow(() -> PlatformException.notFound("Merchant", merchantId));
    }

    @Transactional(readOnly = true)
    public List<Merchant> list() {
        return merchants.findAll();
    }
}
