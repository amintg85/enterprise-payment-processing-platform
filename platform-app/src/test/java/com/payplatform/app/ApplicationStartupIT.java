package com.payplatform.app;

import com.payplatform.app.support.Fixtures.MerchantCredentials;
import com.payplatform.app.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SuppressWarnings("unchecked") // raw Map responses from TestRestTemplate
class ApplicationStartupIT extends IntegrationTestBase {

    @Test
    void allMigrationsAreApplied() {
        Integer applied = jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success", Integer.class);
        assertThat(applied).isEqualTo(7);
    }

    @Test
    void healthEndpointIsPublicAndUp() {
        ResponseEntity<Map> response = rest.getForEntity("/actuator/health", Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("status", "UP");
    }

    @Test
    void openApiDocumentIsPublished() {
        ResponseEntity<Map> response = rest.getForEntity("/v3/api-docs", Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((Map<String, Object>) response.getBody().get("paths")).containsKeys(
                "/api/v1/payments", "/api/v1/orders/{orderId}/checkout", "/api/v1/payments/{paymentId}/refunds",
                "/api/v1/admin/reconciliation/runs", "/api/v1/webhooks/endpoints");
    }

    @Test
    void apiRequiresAuthentication() {
        ResponseEntity<Map> response = rest.getForEntity("/api/v1/payments", Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(problemCode(response)).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void wrongPasswordIsRejected() {
        ResponseEntity<Map> response = rest.withBasicAuth(ADMIN_USER, "not-the-password")
                .getForEntity("/api/v1/admin/merchants", Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void merchantsCannotReachAdminEndpoints() {
        MerchantCredentials merchant = fixtures.merchant(250);
        ResponseEntity<Map> response = as(merchant).getForEntity("/api/v1/admin/ops/summary", Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(problemCode(response)).isEqualTo("FORBIDDEN");
    }

    // Spring Boot disables metric exporters (e.g. /actuator/prometheus) in @SpringBootTest by default,
    // so the access rule for sensitive actuator endpoints is verified on /actuator/metrics.
    @Test
    void metricsEndpointsRequireAdmin() {
        MerchantCredentials merchant = fixtures.merchant(100);
        assertThat(rest.getForEntity("/actuator/metrics", String.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(as(merchant).getForEntity("/actuator/metrics", String.class).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(asAdmin().getForEntity("/actuator/metrics", String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }
}
