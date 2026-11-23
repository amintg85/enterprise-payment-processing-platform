package com.payplatform.core.security;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Authenticated API caller. Merchant principals carry the merchant they act for.
 */
public record PlatformPrincipal(String username, String passwordHash, Role role, UUID merchantId, boolean enabled)
        implements UserDetails {

    public static PlatformPrincipal from(PlatformUser user) {
        return new PlatformPrincipal(user.getUsername(), user.getPasswordHash(), user.getRole(),
                user.getMerchantId(), user.isEnabled());
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public String toString() {
        return "PlatformPrincipal[username=" + username + ", role=" + role + ", merchantId=" + merchantId + "]";
    }
}
