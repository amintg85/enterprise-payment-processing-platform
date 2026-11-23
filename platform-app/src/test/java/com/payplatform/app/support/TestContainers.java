package com.payplatform.app.support;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.List;

/**
 * Singleton infrastructure containers shared by all integration tests in the JVM.
 *
 * <p>Kafka runs as a plain {@code apache/kafka} container configured through environment variables.
 * Testcontainers' Kafka module injects a start script after the container is created, which
 * proved racy on recent Docker Engine versions ("Text file busy"). Pre-allocating the host port
 * lets the advertised listener be configured up front instead.
 *
 * <p>Containers are started from {@link #start()}, not from this class's static initializer, so
 * that configuration lambdas run by Testcontainers worker threads cannot deadlock on class init.
 */
final class TestContainers {

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    private static final int KAFKA_HOST_PORT = freePort();

    static final GenericContainer<?> KAFKA = new GenericContainer<>(DockerImageName.parse("apache/kafka:3.9.0"))
            .withEnv("KAFKA_NODE_ID", "1")
            .withEnv("KAFKA_PROCESS_ROLES", "broker,controller")
            .withEnv("KAFKA_LISTENERS", "PLAINTEXT://:9092,CONTROLLER://:9093")
            .withEnv("KAFKA_ADVERTISED_LISTENERS", "PLAINTEXT://localhost:" + KAFKA_HOST_PORT)
            .withEnv("KAFKA_LISTENER_SECURITY_PROTOCOL_MAP", "CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT")
            .withEnv("KAFKA_CONTROLLER_LISTENER_NAMES", "CONTROLLER")
            .withEnv("KAFKA_CONTROLLER_QUORUM_VOTERS", "1@localhost:9093")
            .withEnv("KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR", "1")
            .withEnv("KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR", "1")
            .withEnv("KAFKA_TRANSACTION_STATE_LOG_MIN_ISR", "1")
            .withEnv("KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS", "0")
            .withEnv("KAFKA_HEAP_OPTS", "-Xms256m -Xmx512m")
            .waitingFor(Wait.forLogMessage(".*Kafka Server started.*", 1).withStartupTimeout(Duration.ofMinutes(2)));

    static {
        KAFKA.setPortBindings(List.of(KAFKA_HOST_PORT + ":9092"));
    }

    private static volatile boolean started;

    private TestContainers() {
    }

    static synchronized void start() {
        if (!started) {
            Startables.deepStart(POSTGRES, REDIS, KAFKA).join();
            started = true;
        }
    }

    static String kafkaBootstrapServers() {
        return "localhost:" + KAFKA_HOST_PORT;
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
