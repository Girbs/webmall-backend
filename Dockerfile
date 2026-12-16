# syntax=docker/dockerfile:1.7
#
# WebMall backend (Spring Boot 3 / Java 17) - multi-stage image.
#
#   docker build -t webmall/backend:local .
#   docker build --build-arg SKIP_TESTS=true -t webmall/backend:local .
#
# The image runs the `postgres` profile and REQUIRES DB_URL, DB_USERNAME and DB_PASSWORD. It never falls back to
# the in-memory H2 database or to the dev profile (mock sign-in + demo data) by accident.
# Smoke test without a database:  docker run --rm -e SPRING_PROFILES_ACTIVE=dev -p 8090:8090 <image>
# Build context: the repository root. Works unchanged on Railway (auto-detected Dockerfile), ECS/Fargate and Compose.
# Orchestration for local use lives in the webmall-infrastructure repo; see DEPLOYMENT.md for Railway.

# ---------------------------------------------------------------------------
# Stage 1 - build: compile, test and split the fat jar into cacheable layers
# ---------------------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace

# Dependencies first: this layer is reused until pom.xml changes.
# No `--mount=type=cache` here on purpose: Railway rejects cache mounts whose id is not `s/<service id>-<path>`,
# and the mount is not portable to other builders. Plain layer caching gives the same benefit.
COPY pom.xml ./
RUN mvn -B -ntp dependency:go-offline

COPY src ./src

ARG SKIP_TESTS=false
# The tests run on the in-memory H2 database; keep Hibernate's SQL echo out of the build log.
ENV SPRING_JPA_SHOW_SQL=false
RUN mvn -B -ntp -DskipTests=${SKIP_TESTS} package \
 && java -Djarmode=tools -jar target/*.jar extract --layers --destination /extracted \
 && mv /extracted/application/*.jar /extracted/application/application.jar

# ---------------------------------------------------------------------------
# Stage 2 - runtime: JRE only, non-root user, layered application
# ---------------------------------------------------------------------------
FROM eclipse-temurin:17-jre-jammy AS runtime

ARG VERSION=dev
ARG REVISION=unknown
LABEL org.opencontainers.image.title="webmall-backend" \
      org.opencontainers.image.description="WebMall Spring Boot backend" \
      org.opencontainers.image.version="${VERSION}" \
      org.opencontainers.image.revision="${REVISION}"

RUN groupadd --system --gid 10001 webmall \
 && useradd --system --uid 10001 --gid webmall --no-create-home --shell /usr/sbin/nologin webmall

WORKDIR /application

# Least-changing layers first so rebuilds only re-ship the application layer.
COPY --from=build --chown=webmall:webmall /extracted/dependencies/ ./
COPY --from=build --chown=webmall:webmall /extracted/spring-boot-loader/ ./
COPY --from=build --chown=webmall:webmall /extracted/snapshot-dependencies/ ./
COPY --from=build --chown=webmall:webmall /extracted/application/ ./

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError" \
    SPRING_PROFILES_ACTIVE=postgres

USER webmall:webmall
EXPOSE 8090

# The listening port is SERVER_PORT, else the platform's PORT (Railway, Heroku-style hosts), else 8090.
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD curl -fsS "http://127.0.0.1:${SERVER_PORT:-${PORT:-8090}}/actuator/health" > /dev/null || exit 1

# `exec` makes the JVM PID 1 so it receives SIGTERM and shuts down gracefully.
ENTRYPOINT ["sh", "-c", "exec java ${JAVA_OPTS} -jar application.jar"]
