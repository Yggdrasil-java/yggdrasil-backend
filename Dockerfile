# Stage 1: Build yggdrasil-core + yggdrasil-backend and craft a minimal Java 25 jlink JRE
FROM maven:3.9-eclipse-temurin-26 AS build
WORKDIR /workspace

ARG YGGDRASIL_CORE_REPO=https://github.com/Yggdrasil-Java/yggdrasil-core.git
ARG YGGDRASIL_CORE_REF=main

RUN apt-get update && apt-get install -y --no-install-recommends git && rm -rf /var/lib/apt/lists/*     && git clone --depth 1 --branch "${YGGDRASIL_CORE_REF}" "${YGGDRASIL_CORE_REPO}" /tmp/yggdrasil-core     && mvn -B -q -f /tmp/yggdrasil-core/pom.xml -DskipTests install     && rm -rf /tmp/yggdrasil-core

COPY pom.xml .
RUN mvn -B -q dependency:go-offline || true

COPY src src
RUN mvn -B -DskipTests package     && java -Djarmode=tools -jar target/yggdrasil-backend-*.jar extract --layers --launcher --destination /workspace/extracted

RUN jlink     --add-modules java.base,java.compiler,java.desktop,java.instrument,java.logging,java.management,java.naming,java.net.http,java.prefs,java.rmi,java.scripting,java.security.jgss,java.security.sasl,java.sql,java.transaction.xa,java.xml,jdk.crypto.ec,jdk.management,jdk.unsupported,jdk.zipfs     --strip-debug     --no-man-pages     --no-header-files     --compress=zip-6     --output /custom-jre

# Stage 2: Minimal hardened non-root Ubuntu 24.04 runtime
FROM ubuntu:24.04
WORKDIR /app

LABEL org.opencontainers.image.source="https://github.com/Yggdrasil-Java/yggdrasil-backend"       org.opencontainers.image.title="Yggdrasil Backend"       org.opencontainers.image.description="Java 25 (jlink) + Spring Boot 4 real-time rule and profiling engine"       org.opencontainers.image.licenses="MIT"

RUN apt-get update     && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y     && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends ca-certificates curl     && rm -rf /var/lib/apt/lists/*     && groupadd -r -g 10001 yggdrasil && useradd -r -u 10001 -g yggdrasil yggdrasil     && mkdir -p /data /tmp     && chown -R yggdrasil:yggdrasil /app /data /tmp

ENV JAVA_HOME=/opt/java
ENV PATH="${JAVA_HOME}/bin:${PATH}"
ENV YGGDRASIL_PORT=8080
ENV YGGDRASIL_DB_PATH=/data/yggdrasil.db
ENV YGGDRASIL_CACHE_SQLITE_PATH=/data/yggdrasil-cache.db
ENV JAVA_TOOL_OPTIONS="-XX:+UseZGC -XX:InitialRAMPercentage=25.0 -XX:MaxRAMPercentage=70.0 -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom"

COPY --from=build /custom-jre ${JAVA_HOME}
COPY --from=build --chown=yggdrasil:yggdrasil /workspace/extracted/dependencies/ ./
COPY --from=build --chown=yggdrasil:yggdrasil /workspace/extracted/spring-boot-loader/ ./
COPY --from=build --chown=yggdrasil:yggdrasil /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=yggdrasil:yggdrasil /workspace/extracted/application/ ./

VOLUME ["/data"]
EXPOSE 8080
USER 10001:10001

HEALTHCHECK --interval=20s --timeout=5s --start-period=15s --retries=4     CMD curl -fsS http://localhost:8080/actuator/health || exit 1

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
