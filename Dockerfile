# syntax=docker/dockerfile:1

# ---- Build stage ------------------------------------------------------------
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

# Copy the build definition first so dependency resolution is cached between source changes.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY platform-core/pom.xml platform-core/
COPY ledger-service/pom.xml ledger-service/
COPY payment-service/pom.xml payment-service/
COPY order-service/pom.xml order-service/
COPY refund-service/pom.xml refund-service/
COPY notification-service/pom.xml notification-service/
COPY admin-service/pom.xml admin-service/
COPY platform-app/pom.xml platform-app/
# Normalise line endings in case the repository was checked out on Windows.
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw

COPY platform-core/src platform-core/src
COPY ledger-service/src ledger-service/src
COPY payment-service/src payment-service/src
COPY order-service/src order-service/src
COPY refund-service/src refund-service/src
COPY notification-service/src notification-service/src
COPY admin-service/src admin-service/src
COPY platform-app/src platform-app/src

RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q -DskipTests package

# ---- Runtime stage ----------------------------------------------------------
FROM eclipse-temurin:21-jre
RUN groupadd --system app && useradd --system --gid app --uid 10001 app
WORKDIR /app
COPY --from=build /workspace/platform-app/target/payment-platform.jar /app/app.jar
USER app
EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
