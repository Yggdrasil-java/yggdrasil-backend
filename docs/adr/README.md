# Architecture Decision Records (ADRs)

Registro das decisões arquiteturais estruturantes do **Yggdrasil**, documentadas no formato **MADR (Markdown Any Decision Records)**.

| ADR | Título | Status | Área |
|---|---|---|---|
| [ADR-001](ADR-001-core-zero-framework-java25.md) | Motor `yggdrasil-core` Zero-Framework em Java 25 | Accepted | Core / Runtime |
| [ADR-002](ADR-002-layered-ddd-architecture.md) | Arquitetura DDD em Camadas sem Tipos Aninhados | Accepted | Arquitetura |
| [ADR-003](ADR-003-pluggable-persistence-sqlite-liquibase-mongodb.md) | Persistência Plugável: SQLite (Liquibase) e MongoDB | Accepted | Dados |
| [ADR-004](ADR-004-hybrid-profiling-ram-redis-streams.md) | Profiling Híbrido em RAM + Replicação via Redis Streams | Accepted | Profiling / Cluster |
| [ADR-005](ADR-005-two-tier-cache-l1-l2.md) | Cache em Duas Camadas (L1 JVM + L2 SQLite/Redis/Memory) | Accepted | Performance / Cache |
| [ADR-006](ADR-006-multitenant-security-rbac-and-4-eyes.md) | Segurança Multi-Tenant (API Keys + OIDC/JWT RBAC) e 4-Eyes | Accepted | Segurança / Governança |
| [ADR-007](ADR-007-observability-otlp-grafana-lgtm.md) | Observabilidade Nativa via OpenTelemetry OTLP e Stack Grafana LGTM | Accepted | Observabilidade |
| [ADR-008](ADR-008-write-behind-and-virtual-threads-sla.md) | Write-Behind Assíncrono e Virtual Threads para SLA < 1s | Accepted | Performance / SLA |
| [ADR-009](ADR-009-live-shadow-challenger-and-semantic-diff.md) | Live Shadow Challenger e Difference Report Semântico Pré-Go-Live | Accepted | Governança / Qualidade |
| [ADR-010](ADR-010-transactional-outbox-webhooks.md) | Webhooks Assíncronos com Outbox Durável, HMAC-SHA256 e DLQ | Accepted | Integração / Resiliência |
