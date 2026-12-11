# Yggdrasil Backend

[![CI](https://github.com/Yggdrasil-Java/yggdrasil-backend/actions/workflows/ci.yml/badge.svg)](https://github.com/Yggdrasil-Java/yggdrasil-backend/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/Yggdrasil-Java/yggdrasil-backend)](https://github.com/Yggdrasil-Java/yggdrasil-backend/releases)
[![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4.0-0B6E4F)](https://spring.io/projects/spring-boot)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Layered **DDD Spring Boot 4 + Java 25** runtime, authoring, governance, and observability server powering the **Yggdrasil** real-time decision engine (`SLA < 1s`).

## Ecosystem

| Repository | Purpose |
| --- | --- |
| **[yggdrasil-core](https://github.com/Yggdrasil-Java/yggdrasil-core)** | Pure Java 25 rule engine, 47 operators, RAM profiling, Virtual Threads backtesting |
| **[yggdrasil-backend](https://github.com/Yggdrasil-Java/yggdrasil-backend)** | Spring Boot 4 DDD REST API, SQLite/MongoDB, L1/L2 cache, JWT RBAC, 4-Eyes, OTLP |
| **[yggdrasil-frontend](https://github.com/Yggdrasil-Java/yggdrasil-frontend)** | Angular 19 visual studio, Rule Chip Studio, BPMN 2.0 flow, 7-step Wizard, APM |
| **[yggdrasil-infra](https://github.com/Yggdrasil-Java/yggdrasil-infra)** | Docker Compose, Kubernetes Helm Chart, AWS Terraform (`sa-east-1`), LGTM alerts, k6 |

## Highlights

- **Pluggable Storage & Cache**: `SQLITE` (WAL + Liquibase) or `MONGODB` / Amazon DocumentDB; L1 in-memory + L2 `SQLITE`, `REDIS` (with Pub/Sub & Redis Streams event replication), or `MEMORY`.
- **Enterprise Security & Governance**: `PBKDF2WithHmacSHA256` user accounts, `HS256`/`RS256` JWT RBAC (`ADMIN`, `APPROVER`, `AUTHOR`, `VIEWER`), Mandator-scoped `X-API-Key`, and 4-Eyes Dual-Control promotion workflow.
- **Scale & SLA < 1s**: Java 25 Virtual Threads, async write-behind persistence pipeline, Live Shadow Challenger evaluation, transactional HMAC-SHA256 Webhook Outbox, and graceful shutdown (`25s`).
- **Native Observability**: OpenTelemetry OTLP (Metrics + Traces + Logs) + `/actuator/prometheus` + `/api/v1/observability/overview`.

## Architecture & ADRs

Full engineering documentation lives in [`docs/`](docs/):
- [Architecture Guide](docs/ARCHITECTURE.md)
- [Functional & Non-Functional Specification](docs/SPECIFICATION.md)
- [Security & 4-Eyes Model](docs/SECURITY.md)
- [Performance & SLA < 1s](docs/PERFORMANCE.md)
- [SRE Runbook](docs/RUNBOOK.md)
- [10 Architecture Decision Records (ADRs)](docs/adr/README.md)

## Running Locally

```bash
# Install yggdrasil-core locally first (or configure GitHub Packages in ~/.m2/settings.xml)
git clone https://github.com/Yggdrasil-Java/yggdrasil-core.git /tmp/yggdrasil-core
mvn -f /tmp/yggdrasil-core/pom.xml -DskipTests install

# Run backend tests & server
mvn test
mvn spring-boot:run
```

For full-stack Docker Compose, Kubernetes Helm, and AWS Terraform deployments, see **[yggdrasil-infra](https://github.com/Yggdrasil-Java/yggdrasil-infra)**.
