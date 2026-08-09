# --- Build stage -----------------------------------------------------------
FROM maven:3.9-eclipse-temurin-11 AS build
WORKDIR /build

# Cache dependencies separately from source so `docker compose up` rebuilds
# are fast when you're only touching Java files.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q clean package -DskipTests

# --- Runtime stage -----------------------------------------------------------
FROM eclipse-temurin:11-jre-jammy
WORKDIR /app

# curl is used by the docker-compose healthcheck to poll /internal/health
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

RUN useradd --system --create-home appuser
COPY --from=build /build/target/kv-store.jar app.jar
RUN mkdir -p /data && chown -R appuser:appuser /app /data
USER appuser

ENV PORT=8080
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
