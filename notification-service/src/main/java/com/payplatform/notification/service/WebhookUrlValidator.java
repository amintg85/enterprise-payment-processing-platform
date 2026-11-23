package com.payplatform.notification.service;

import com.payplatform.core.error.PlatformException;
import com.payplatform.notification.config.WebhookProperties;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;

/**
 * Guards against server-side request forgery through merchant-supplied webhook URLs.
 *
 * <p>Limitation: the check runs at registration time only. A hostname that later resolves to a
 * private address (DNS rebinding) is not re-validated at delivery time.
 */
@Component
public class WebhookUrlValidator {

    private final WebhookProperties properties;

    public WebhookUrlValidator(WebhookProperties properties) {
        this.properties = properties;
    }

    public URI validate(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw invalid("Malformed URL");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        boolean schemeAllowed = scheme.equals("https") || (scheme.equals("http") && properties.isAllowHttp());
        if (!schemeAllowed) {
            throw invalid("Webhook URLs must use https");
        }
        if (uri.getHost() == null || uri.getUserInfo() != null) {
            throw invalid("Webhook URL must have a host and no credentials");
        }
        if (!properties.isAllowPrivateNetworks()) {
            try {
                for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
                    if (isInternal(address)) {
                        throw invalid("Webhook URL resolves to a non-public address");
                    }
                }
            } catch (UnknownHostException e) {
                throw invalid("Webhook host cannot be resolved");
            }
        }
        return uri;
    }

    static boolean isInternal(InetAddress address) {
        return address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
                || address.isAnyLocalAddress() || address.isMulticastAddress()
                || isUniqueLocalIpv6(address);
    }

    private static boolean isUniqueLocalIpv6(InetAddress address) {
        byte[] bytes = address.getAddress();
        return bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC;
    }

    private static PlatformException invalid(String message) {
        return PlatformException.badRequest("INVALID_WEBHOOK_URL", message);
    }
}
