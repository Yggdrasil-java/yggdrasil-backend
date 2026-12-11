# Yggdrasil — Arquitetura de Software (C4 Model & Fluxos)

Este documento descreve a arquitetura do **Yggdrasil** em níveis **C4 (Context, Container, Component)** e os principais fluxos de execução em tempo real, governança 4-Eyes e escala em cluster.

---

## 1. C4 — Nível 1: Diagrama de Contexto do Sistema

```mermaid
flowchart LR
    APP["Aplicacao Cliente\n(Pagamentos / PIX / Cartoes)"] -->|"POST /evaluate\nX-API-Key (< 1s SLA)"| YGG["Yggdrasil\nRule & Decision Engine"]
    ANALYST["Analista / Aprovador\n(UI Angular / Swagger)"] -->|"HTTPS + OIDC/JWT\n(RBAC & 4-Eyes)"| YGG
    IDP["Provedor OIDC / JWKS\n(Keycloak / Auth0 / Entra)"] -.->|"Chaves Publicas RS256"| YGG
    YGG -->|"Webhooks Assincronos\nHMAC-SHA256 (Outbox)"| EXT["Sistemas Downstream\n(Antifraude / Case Mgmt / SIEM)"]
    YGG -->|"OTLP HTTP\nMetrics + Traces + Logs"| LGTM["Grafana LGTM\n(Loki, Grafana, Tempo, Prometheus)"]
```

---

## 2. C4 — Nível 2: Diagrama de Containers (Sidecar vs Cluster)

O Yggdrasil opera em **duas topologias** usando exatamente o mesmo binário/imagem Docker:

1. **Modo Sidecar (Dev / Pequena e Média Escala)**: 1 container `yggdrasil` (SQLite + Cache SQLite + LGTM).
2. **Modo Cluster Multi-Réplica (Alta Escala)**: N réplicas `yggdrasil` stateless-friendly atrás de Load Balancer + **MongoDB** (persistência compartilhada) + **Redis** (Cache L2 + Pub/Sub invalidação L1 + Redis Streams replicação de profiling em RAM).

```mermaid
flowchart TD
    LB["Load Balancer / Ingress"] --> NODE1["Yggdrasil Node 1\n(Java 25 + Spring Boot 4 + Angular SPA)"]
    LB --> NODE2["Yggdrasil Node 2\n(Java 25 + Spring Boot 4 + Angular SPA)"]

    subgraph DataLayer["Persistencia & Cache Plugavel"]
        DB[("SQLite (Liquibase)\nou MongoDB")]
        REDIS[("Redis 7\nL2 Cache + Pub/Sub + Streams")]
    end

    subgraph ObsLayer["Observabilidade (Stack LGTM)"]
        LGTM["grafana/otel-lgtm\nGrafana :3000 | OTLP :4318"]
    end

    NODE1 -->|"Write-Behind Batch\n& Read Metadata"| DB
    NODE2 -->|"Write-Behind Batch\n& Read Metadata"| DB
    NODE1 <-->|"L2 Cache + Invalidacao L1\n+ Redis Streams (XADD/XREAD)"| REDIS
    NODE2 <-->|"L2 Cache + Invalidacao L1\n+ Redis Streams (XADD/XREAD)"| REDIS
    NODE1 -->|"OTLP HTTP"| LGTM
    NODE2 -->|"OTLP HTTP"| LGTM
```

---

## 3. C4 — Nível 3: Componentes Internos (DDD em Camadas)

### 3.1 Módulo `yggdrasil-core` (Zero-Framework Java 25)
- `domain/mandator`: entidade `Mandator` (incluindo `dualControlEnabled`).
- `model` + `model/operator`: `ModelRevision`, `Rule`, `FinalRule`, `ConditionGroup`/`ConditionLeaf`, `AttributeDefinition`, `DecisionDefinition` e 7 enums de operadores (47 operadores).
- `engine`: `RuleEngine`, `CompiledRevision`, `FactContext`, `EvaluationResult`, `TraceLevel` (`FULL`, `MATCHED_ONLY`, `NONE`).
- `profiling`: `ProfilingEngine`, `InMemoryEventStore` (índices compostos + `RetentionPolicy`), `CounterDefinition`, `PrecedentDefinition`, `EventSearchService`.
- `governance`: `RevisionManager` (máquina de estados `CHALLENGER` ↔ `PENDING_APPROVAL` → `CHAMPION` → `ARCHIVED`) e `ModelRevisionDiffer`.
- `simulation`: `SimulationEngine` (execução paralela em Virtual Threads), `SimulationReport`, `SimulationEventDiff`.
- `validation` & `serialization`: `ModelRevisionValidator` (profundidade máx. 16) e `ModelSerializer` (Jackson 3).

### 3.2 Módulo `yggdrasil-backend` (4 Camadas DDD)

| Camada | Pacote | Responsabilidade |
|---|---|---|
| **Domain** | `dev.yggdrasil.backend.domain` | Portas (`*Store`), modelos de domínio (`MandatorApiKey`, `PromotionRequest`, `ShadowDeployment`, `WebhookSubscription`, `WebhookOutboxMessage`, `EvaluationAudit*`) e exceções (`ResourceNotFoundException`, `AccessDeniedException`). |
| **Application** | `dev.yggdrasil.backend.application` | Orquestração de casos de uso (`DecisionEvaluationService`, `ModelRevisionService`, `MandatorService`, `ReferenceListService`, `EventHistoryService`, `SimulationService`, `ApiKeyService`, `ShadowDeploymentService`, `WebhookService`, `WebhookOutboxDispatcher`). |
| **API** | `dev.yggdrasil.backend.api` + `api.dto` | Controllers REST, `GlobalExceptionHandler` (RFC-7807), `SpaForwardingController` e DTOs de entrada/saída (zero records aninhados). |
| **Infrastructure** | `dev.yggdrasil.backend.infrastructure` | `cache/` (L1/L2 SQLite/Redis/Memory), `persistence/` (`HybridEventStore`, `AsyncWriteBehindPersistencePipeline`, `RedisStreamsEventReplicationBridge`, `sqlite/`, `mongo/`), `security/` (`YggdrasilSecurityFilter`, `JwtTokenVerifier`, `ApiKeyHasher`, `WebhookSignatureSigner`), `observability/` (`EngineObservabilityRecorder`, coletores lock-free), `configuration/`. |

### 3.3 Módulo `yggdrasil-frontend` (5 Camadas DDD — Angular 19)

| Camada | Diretório | Responsabilidade |
|---|---|---|
| **Domain** | `src/app/domain/` | Contratos TypeScript, modelos de diff, segurança, escala, observabilidade e layout BPMN (`bpmn-flow.builder.ts`). |
| **Application** | `src/app/application/` | Facades baseadas em Angular Signals (`AuthoringFacade`, `MandatorFacade`, `ObservabilityFacade`, `SecurityFacade`, `ScaleFacade`, etc.). |
| **Infrastructure** | `src/app/infrastructure/` | Gateways/repositórios HTTP + `authInterceptor`. |
| **UI Components** | `src/app/ui/components/` | Componentes puros reutilizáveis (Rule Builder, Condition Trace Tree, BPMN SVG, Revision Diff Viewer, Throughput/Latency Chart). |
| **UI Pages** | `src/app/ui/pages/` | Telas lazy-loaded (`Dashboard`, `Mandators`, `Revisions`, `ReferenceLists`, `Playground`, `EventSearch`, `Simulations`, `Docs`). |

---

## 4. Fluxos Críticos (Diagramas de Sequência)

### 4.1 Avaliação em Tempo Real (`POST /evaluate/{modelKey}` — SLA < 1s)

```mermaid
sequenceDiagram
    autonumber
    participant Client as Sistema Chamador
    participant Filter as YggdrasilSecurityFilter
    participant Eval as DecisionEvaluationService
    participant Cache as L1 CompiledRevisionCache
    participant Engine as RuleEngine + ProfilingEngine
    participant RAM as HybridEventStore (RAM)
    participant Async as Virtual Threads (Write-Behind / Shadow / Outbox / Redis)

    Client->>Filter: POST /evaluate/{modelKey} + X-API-Key
    Filter->>Filter: Valida hash SHA-256 em Cache L1 (0 DB I/O)
    Filter->>Eval: evaluateLive(mandatorId, modelKey, event)
    Eval->>Cache: getChampion(mandatorId, modelKey) [L1 hit ~0.01ms]
    Eval->>Engine: evaluate(compiledChampion, scopedEvent)
    Engine->>RAM: findBatch(lookups) [O(1) indices compostos em RAM]
    Engine->>RAM: record(event) [atualiza RAM primeiro]
    RAM-->>Async: submitEvent(write-behind) + XADD Redis Streams
    Engine-->>Eval: EvaluationResult (~0.3–3ms)
    Eval-->>Async: submitAudit(write-behind)
    Eval-->>Async: triggerShadowIfApplicable(Virtual Thread)
    Eval-->>Async: enqueueDecisionNotifications(Outbox)
    Eval-->>Client: 200 OK + X-Yggdrasil-Latency-Us + X-Yggdrasil-Sla-Status
```

### 4.2 Fluxo de Governança 4-Eyes (Dual-Control)

```mermaid
sequenceDiagram
    autonumber
    participant Author as AUTHOR (test-author)
    participant API as ModelRevisionController
    participant Svc as ModelRevisionService
    participant Approver as APPROVER (test-approver)
    participant Cache as CompiledRevisionCache + Redis Pub/Sub

    Author->>API: GET /revisions/{id}/pre-go-live-diff
    API-->>Author: RevisionDiffReport + ImpactSummary
    Author->>API: POST /revisions/{id}/request-promotion
    API->>Svc: submitForApproval (CHALLENGER -> PENDING_APPROVAL)
    Svc-->>Author: PromotionRequest (PENDING)

    Note over Author,Svc: Se o mesmo autor tentar aprovar a propria solicitacao -> 403 AccessDeniedException

    Approver->>API: POST /revisions/{id}/approve-promotion
    API->>Svc: Valida revisor != solicitante e promove PENDING_APPROVAL -> CHAMPION
    Svc->>Cache: Atualiza L1/L2 e publica invalidacao Redis Pub/Sub
    Svc-->>Approver: PromotionResult (Novo CHAMPION ativo em todo o cluster)
```
