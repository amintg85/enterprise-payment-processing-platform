package com.payplatform.notification.service;

import com.payplatform.core.error.PlatformException;
import com.payplatform.notification.config.WebhookProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookSecurityTest {

    private final WebhookUrlValidator strict = new WebhookUrlValidator(new WebhookProperties());

    @Test
    void signatureVerifiesOnlyForSameSecretTimestampAndBody() {
        String sig = WebhookSigner.sign("whsec_a", 1700000000L, "{\"x\":1}");
        assertThat(sig).startsWith("v1=").hasSize(3 + 64);
        assertThat(WebhookSigner.verify("whsec_a", 1700000000L, "{\"x\":1}", sig)).isTrue();
        assertThat(WebhookSigner.verify("whsec_b", 1700000000L, "{\"x\":1}", sig)).isFalse();
        assertThat(WebhookSigner.verify("whsec_a", 1700000001L, "{\"x\":1}", sig)).isFalse();
        assertThat(WebhookSigner.verify("whsec_a", 1700000000L, "{\"x\":2}", sig)).isFalse();
        assertThat(WebhookSigner.verify("whsec_a", 1700000000L, "{\"x\":1}", null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://127.0.0.1/hook", "https://10.0.0.5/hook", "https://192.168.1.1/hook",
            "https://172.16.0.1/hook", "https://169.254.169.254/latest/meta-data", "https://[::1]/hook",
            "https://0.0.0.0/hook", "https://[fd00::1]/hook"})
    void rejectsInternalAddresses(String url) {
        assertThatThrownBy(() -> strict.validate(url)).isInstanceOf(PlatformException.class)
                .hasMessageContaining("non-public");
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://93.184.215.14/hook", "ftp://93.184.215.14/x", "not a url", "https://user:pw@93.184.215.14/"})
    void rejectsInsecureOrMalformedUrls(String url) {
        assertThatThrownBy(() -> strict.validate(url)).isInstanceOf(PlatformException.class);
    }

    @Test
    void acceptsPublicHttpsAddress() {
        assertThat(strict.validate("https://93.184.215.14/webhooks").getHost()).isEqualTo("93.184.215.14");
    }

    @Test
    void developmentFlagsRelaxPolicy() {
        WebhookProperties dev = new WebhookProperties();
        dev.setAllowHttp(true);
        dev.setAllowPrivateNetworks(true);
        assertThat(new WebhookUrlValidator(dev).validate("http://127.0.0.1:8080/hook").getPort()).isEqualTo(8080);
    }
}
