package com.payplatform.app.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Map;
import java.util.UUID;

/**
 * Base class for integration tests. Starts PostgreSQL, Redis and Kafka once per JVM (singleton
 * containers) and boots the full application on a random port. All test classes share one Spring
 * context; tests isolate themselves by creating their own merchants and customers.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    protected static final String ADMIN_USER = "test-admin";
    protected static final String ADMIN_PASSWORD = "test-admin-password";

    static {
        TestContainers.start();
        // Asynchronous assertions often query rows that do not exist yet; keep polling instead of failing.
        org.awaitility.Awaitility.ignoreExceptionsByDefault();
    }

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", TestContainers.POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", TestContainers.POSTGRES::getUsername);
        registry.add("spring.datasource.password", TestContainers.POSTGRES::getPassword);
        registry.add("spring.data.redis.host", TestContainers.REDIS::getHost);
        registry.add("spring.data.redis.port", () -> TestContainers.REDIS.getMappedPort(6379));
        registry.add("spring.kafka.bootstrap-servers", TestContainers::kafkaBootstrapServers);
    }

    @Autowired
    protected TestRestTemplate rest;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    private ApplicationContext context;

    protected Fixtures fixtures;

    @BeforeEach
    void initFixtures() {
        fixtures = new Fixtures(context);
    }

    // ---- HTTP helpers ------------------------------------------------------------------------

    protected TestRestTemplate as(Fixtures.MerchantCredentials merchant) {
        return rest.withBasicAuth(merchant.username(), merchant.password());
    }

    protected TestRestTemplate asAdmin() {
        return rest.withBasicAuth(ADMIN_USER, ADMIN_PASSWORD);
    }

    protected static HttpHeaders idempotencyKey(String key) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (key != null) {
            headers.set("Idempotency-Key", key);
        }
        return headers;
    }

    protected static String newKey() {
        return "test-" + UUID.randomUUID();
    }

    protected <T> ResponseEntity<T> postIdempotent(TestRestTemplate client, String url, Object body, String key,
                                                   Class<T> type) {
        return client.exchange(url, HttpMethod.POST, new HttpEntity<>(body, idempotencyKey(key)), type);
    }

    @SuppressWarnings("unchecked")
    protected static String problemCode(ResponseEntity<Map> response) {
        Map<String, Object> body = response.getBody();
        return body == null ? null : (String) body.get("code");
    }
}
