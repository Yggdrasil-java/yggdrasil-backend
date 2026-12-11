# Yggdrasil — Especificação de Requisitos (RF & RNF)

> **Versão:** 1.0  
> **Padrão:** IEEE 830 / ISO/IEC/IEEE 29148 adaptado para motores de decisão em tempo real  
> **Domínio:** Motor de Regras, Profiling Comportamental e Decisão em Tempo Real (inspirado no IBM Safer Payments)

---

## 1. Visão Geral & Escopo

O **Yggdrasil** é um motor de decisão em tempo real plugável via container Docker (ou biblioteca embarcada `yggdrasil-core` em Java 25) projetado para detecção de fraude financeira, controle de risco transacional, compliance e orquestração de regras de negócio de baixa latência.

### 1.1 Atores & Perfis (RBAC)

| Perfil / Ator | Autenticação | Responsabilidades Principais |
|---|---|---|
| **Sistema Chamador (Runtime)** | `X-API-Key` (escopo de 1 Mandator) | Enviar eventos para avaliação síncrona (`/evaluate`) ou em lote (`/evaluate/.../batch`) |
| **VIEWER** | OIDC / JWT (`VIEWER`) | Consultar Dashboard, Revisões, Histórico, Playground (dry-run), Simulações e Diffs |
| **AUTHOR** | OIDC / JWT (`AUTHOR`) | Criar/editar revisões `CHALLENGER`, gerenciar Listas (Masterdata), configurar Shadow e solicitar promoção |
| **APPROVER** | OIDC / JWT (`APPROVER`) | Revisar Change Report pré-go-live, aprovar/rejeitar promoções 4-Eyes (`PENDING_APPROVAL` → `CHAMPION`) e executar rollback emergencial |
| **ADMIN** | OIDC / JWT (`ADMIN`) | Gerenciar Mandators, ativar/desativar 4-Eyes, emitir/revogar API Keys, configurar Webhooks Outbox e purgar caches |

---

## 2. Requisitos Funcionais (RF)

### 2.1 Multi-Tenancy & Governança de Modelos

| ID | Requisito Funcional | Critério de Aceite / Implementação | Prioridade |
|---|---|---|---|
| **RF-001** | Gerenciar **Mandators** isolados (criação, edição, ativação/desativação, listagem) | Cada Mandator isola revisões, listas de referência, eventos, auditoria, API Keys e webhooks (`MandatorService`, `/api/v1/mandators`). | Essencial |
| **RF-002** | Versionar modelos com ciclo **Champion / Challenger / Pending Approval / Archived** | Apenas 1 revisão `CHAMPION` ativa por `(mandatorId, modelKey)`; `CHAMPION` e `ARCHIVED` são imutáveis (`RevisionManager`). | Essencial |
| **RF-003** | Clonar qualquer revisão existente para um novo rascunho `CHALLENGER` | Incrementa `version` automaticamente e preserva regras, counters, precedents, atributos e decisões (`ModelRevisionService.cloneAsChallenger`). | Essencial |
| **RF-004** | Validar semanticamente revisões antes de salvar ou promover | `ModelRevisionValidator` verifica profundidade máxima de árvore, campos obrigatórios, operadores válidos, listas referenciadas e ciclos. | Essencial |
| **RF-005** | Gerar **Difference Report Semântico** entre duas revisões (e Pre-Go-Live Change Report) | `ModelRevisionDiffer` calcula itens adicionados/modificados/removidos por seção + impacto operacional (novos índices de profiling e listas). | Essencial |
| **RF-006** | Suportar governança **4-Eyes (Dual-Control)** configurável por Mandator | Quando `dualControlEnabled=true`, `AUTHOR` submete `CHALLENGER` → `PENDING_APPROVAL` e um **usuário diferente** com perfil `APPROVER`/`ADMIN` aprova ou rejeita (`403` em auto-aprovação). | Essencial |
| **RF-007** | Executar **Rollback Emergencial** instantâneo para qualquer revisão arquivada | `APPROVER`/`ADMIN` reativa revisão anterior como `CHAMPION` e invalida cache L1/L2 em cluster (`ModelRevisionService.rollback`). | Essencial |
| **RF-008** | Registrar trilha imutável de governança (`governance_audit`) e aprovações (`promotion_requests`) | Toda criação, solicitação, aprovação, rejeição, promoção e rollback grava ator, timestamp e motivo. | Essencial |

### 2.2 Motor de Regras, Operadores & Decisões

| ID | Requisito Funcional | Critério de Aceite / Implementação | Prioridade |
|---|---|---|---|
| **RF-009** | Avaliar árvores lógicas arbitrárias (`AND`, `OR`, `NOT`) sobre fatos JSON aninhados | `FactContext` resolve caminhos por ponto e índices de lista (`card.bin`, `items.0.amount`) sem exceções de overflow. | Essencial |
| **RF-010** | Prover catálogo extensível de **47 operadores** em 7 categorias | `Comparison`, `Text`, `Collection`, `ReferenceList`, `Temporal`, `NetworkGeolocation` (CIDR, Haversine, velocidade) e `Nullability`, com comparação campo-a-campo e fator multiplicativo (`@campo * fator`). | Essencial |
| **RF-011** | Suportar modos de regra (`ACTIVE`, `SHADOW`, `DISABLED`) e janela de vigência (`validFrom`/`validUntil`) | Regras `SHADOW` registram disparo sem impactar score/decisão; regras fora da janela são puladas com motivo registrado no trace. | Essencial |
| **RF-012** | Suportar estratégias de execução (`ALL_RULES`, `HIGHEST_SEVERITY`, `FIRST_MATCH`) e modos de score (`ADDITIVE`, `MAXIMUM`, `OVERRIDE`) | Executa Regras Padrão ordenadas por prioridade, seguido de **Final Rules** com acesso a `_score`, `_matchedRuleCount`, `_decision`, `_reasonCodes`. | Essencial |
| **RF-013** | Gerenciar **Listas de Referência (Masterdata)** com lookup $O(1)$ case-insensitive | `ReferenceList` com expiração opcional por entrada, cache L1/L2 com invalidação em cluster (`/api/v1/mandators/{id}/lists`). | Essencial |
| **RF-014** | Expor catálogo de atributos (`AttributeDefinition`) e metadados do motor via API | `/api/v1/metadata` retorna operadores, tipos suportados, agregadores e decisões padrão para alimentar o Rule Builder e a Documentação. | Importante |

### 2.3 Profiling Comportamental (Counters & Precedents)

| ID | Requisito Funcional | Critério de Aceite / Implementação | Prioridade |
|---|---|---|---|
| **RF-015** | Calcular **Counters** em janelas deslizantes com índices compostos e filtros condicionais | 11 agregações (`COUNT`, `SUM`, `AVERAGE`, `MINIMUM`, `MAXIMUM`, `MEDIAN`, `STANDARD_DEVIATION`, `PERCENTILE_95`, `DISTINCT_COUNT`, `FIRST`, `LAST`). | Essencial |
| **RF-016** | Calcular **Precedents** (comparação com o evento anterior da mesma chave) | 5 operações (`PREVIOUS_VALUE`, `SECONDS_SINCE_PREVIOUS`, `CHANGED_FROM_PREVIOUS`, `GEO_DISTANCE_KILOMETERS`, `GEO_SPEED_KILOMETERS_PER_HOUR`). | Essencial |
| **RF-017** | Coalescer consultas de profiling em lote único (`findBatch`) | `ProfilingEngine` agrupa todas as chaves necessárias de um evento em uma única chamada ao `EventStore`, evitando múltiplas varreduras. | Essencial |
| **RF-018** | Manter memória quente sincronizada em cluster via **Redis Streams** | `RedisStreamsEventReplicationBridge` publica eventos em `XADD` e aplica eventos de nós pares via `XREAD BLOCK` sem loop próprio (`originNodeId`). | Importante |

### 2.4 Avaliação, Simulação, Pesquisa Histórica & BPMN

| ID | Requisito Funcional | Critério de Aceite / Implementação | Prioridade |
|---|---|---|---|
| **RF-019** | Avaliar eventos individuais (`/evaluate/{modelKey}`) e em lote (`/evaluate/{modelKey}/batch`) | Suporta execução sequencial ou paralela em Virtual Threads e `TraceLevel` configurável (`FULL`, `MATCHED_ONLY`, `NONE`). | Essencial |
| **RF-020** | Executar **Playground (Dry-Run)** em qualquer revisão com trace completo | Nunca grava evento no `EventStore` nem dispara webhooks (`recordEvent=false`, `TraceLevel.FULL`). | Essencial |
| **RF-021** | Renderizar **Fluxo Interativo estilo BPMN** da execução da transação | Visualizador SVG no Playground e na Auditoria persistida com inspeção por nó (`ConditionTraceTree`) e exportação SVG. | Importante |
| **RF-022** | Pesquisar histórico de meses com filtros arbitrários, paginação, agregações e facets | `EventSearchService` executa filtros declarativos, ordenação (`ASCENDING`/`DESCENDING`) e estatísticas inline em uma única chamada (`POST /events/search`). | Essencial |
| **RF-023** | Executar **Simulação Multi-Challenger (Backtesting)** em paralelo com Virtual Threads | Compara `Champion` vs N `Challengers` sobre eventos históricos rotulados (`FRAUD`/`GENUINE`), gerando `Catch Rate`, `False Positive Rate`, `Precision`, matriz de transição e diffs por evento. | Essencial |
| **RF-024** | Executar **Live Shadow Challenger** em tráfego real com amostragem configurável (1–100%) | `ShadowDeploymentService` avalia Challenger assincronamente em Virtual Thread sem alterar resposta live, registrando taxa de divergência. | Importante |

### 2.5 Integrações, Segurança & Observabilidade

| ID | Requisito Funcional | Critério de Aceite / Implementação | Prioridade |
|---|---|---|---|
| **RF-025** | Notificar sistemas externos via **Webhooks Assíncronos com Outbox e Retry** | `WebhookOutboxDispatcher` envia payload JSON assinado com `X-Yggdrasil-Signature-256` (HMAC-SHA256), aplica backoff exponencial, move para `DEAD_LETTER` após `maxRetries` e permite reenvio manual. | Importante |
| **RF-026** | Autenticar chamadas runtime com **API Keys** por Mandator (prefixo `ygg_`, hash SHA-256) | Chave bruta exibida uma única vez na criação; isolada ao `mandatorId` dono; revogação imediata com evicção L1. | Essencial |
| **RF-027** | Autenticar UI/Admin com **OIDC/JWT (RS256 via JWKS ou HS256)** e matriz RBAC | Alternável via `YGGDRASIL_SECURITY_ENABLED`; em modo dev (`false`), permite trocar ator via `X-Yggdrasil-Actor` para testar 4-Eyes. | Essencial |
| **RF-028** | Exportar telemetria nativa via **OpenTelemetry OTLP** (Métricas, Traces e Logs) + Prometheus | Integração pronta com `grafana/otel-lgtm` e 3 dashboards pré-provisionados (APM RED/Apdex, Motor de Regras, JVM/Runtime). | Essencial |
| **RF-029** | Prover **Console de Monitoramento Interno** em chamada única (`/api/v1/observability/overview`) | Exibe throughput, p50/p95/p99, SLA, JVM Heap/GC/CPU, Cache L1/L2, Write-Behind, Redis Streams, Shadow, Outbox e Auditoria com BPMN. | Importante |
| **RF-030** | Prover **Central de Documentação, Catálogo Vivo de Operadores, ADRs e FAQ** na UI (`/docs`) | Pesquisa instantânea, exemplos copiáveis e catálogo de operadores sincronizado dinamicamente com `/api/v1/metadata`. | Importante |

---

## 3. Requisitos Não Funcionais (RNF)

| ID | Categoria | Requisito Não Funcional | Meta Verificável | Mecanismo de Garantia |
|---|---|---|---|---|
| **RNF-001** | **Latência (SLA)** | Toda transação síncrona `/evaluate/{modelKey}` deve responder dentro do SLA rígido | **SLA máximo: < 1.000 ms** · **Meta operacional: p99 < 25 ms, p50 < 3 ms** | `CompiledRevision` em L1, `InMemoryEventStore` indexado, `AsyncWriteBehindPersistencePipeline`, L1 API Key/List cache, header `X-Yggdrasil-Sla-Status` e alerta `yggdrasil_evaluations_sla_breaches_total`. |
| **RNF-002** | **Concorrência & Lock-Free** | Hot paths de avaliação e observabilidade não podem bloquear Virtual Threads (*thread pinning*) | **0 blocos `synchronized`** em `core/engine`, `core/profiling` e `backend/observability` | `ConcurrentHashMap`, `LongAdder`, `ReentrantLock` onde aplicável, `ArrayBlockingQueue`, Java 25 Virtual Threads (`spring.threads.virtual.enabled=true`). |
| **RNF-003** | **Eficiência de Memória & Container** | Rodar leve como sidecar Docker com baixo footprint | Imagem runtime **~145 MB** (`jlink` custom JRE + Layered JAR), `mem_limit: 512m`, retenção TTL + limite de eventos por Mandator | `RetentionPolicy` no `InMemoryEventStore`, `Dockerfile` multi-stage, ZGC / JVM container-aware. |
| **RNF-004** | **Portabilidade de Dados** | Suportar troca de banco e cache sem alteração de código de negócio | Paridade 100% entre **SQLite (Liquibase)** e **MongoDB**, e entre **SQLite / Redis / Memory** no L2 | Portas de domínio (`*Store`, `CacheBackend`), ativação por `@ConditionalOnProperty`. |
| **RNF-005** | **Durabilidade & Backpressure** | Escritas assíncronas não devem perder eventos em pico ou shutdown | Drain completo em `@PreDestroy` + fallback síncrono automático quando fila atingir 100% | `AsyncWriteBehindPersistencePipeline` com `flushNow()` e contador `backpressureFallbackCount`. |
| **RNF-006** | **Isolamento Multi-Tenant** | Um Mandator jamais pode ler, alterar ou avaliar dados de outro Mandator | Validação estrita de `mandatorId` em API Keys, consultas SQL/Mongo e índices de RAM | `AuthenticatedPrincipal.canEvaluateMandator(...)`, scoping forçado em `DecisionEvaluationService`. |
| **RNF-007** | **Segurança de Credenciais** | Segredos nunca devem ser persistidos em texto claro ou expostos em respostas de listagem | API Keys armazenadas apenas em **SHA-256**; Webhooks retornam apenas `hasSigningSecret: boolean` | `ApiKeyHasher`, `WebhookSubscriptionResponse`, assinaturas HMAC-SHA256 (`WebhookSignatureSigner`). |
| **RNF-008** | **Segurança de Entrada (Anti-DoS)** | Regras malformadas não podem derrubar a JVM por recursão ou regex catastrófico | Profundidade máxima de árvore validada (`MAX_CONDITION_DEPTH = 16`), cache limitado de `Pattern` | `ModelRevisionValidator`, `CompiledRevision`. |
| **RNF-009** | **Auditabilidade & Rastreabilidade** | Toda decisão crítica e alteração de regra deve ser reconstruível | Trace persistido conforme `AuditTracePolicy` (`ALWAYS`, `ALERTS_ONLY`, `NEVER`) + `governance_audit` + `traceId/spanId` nos logs | `EvaluationAuditStore`, OpenTelemetry correlation logging. |
| **RNF-010** | **Arquitetura Limpa (DDD)** | Separação rigorosa entre motor puro, casos de uso, API e infraestrutura | `core` sem dependência Spring/Servlet; `backend` em 4 camadas (`domain`, `application`, `api`, `infrastructure`); `frontend` em 5 camadas; 0 tipos aninhados no backend | Validado por revisão estrutural e testes de módulo independentes. |
| **RNF-011** | **Testabilidade (BDD + Integração)** | Regras de negócio verificáveis por especificação executável e testes ponta a ponta | Suite **JUnit 5 + Cucumber BDD (PT-BR)** no `core` (`scope=test`) + testes Spring Boot no `backend` | `core/src/test/resources/features`, `YggdrasilBackendIntegrationTest`, `SecurityAndDualControlTest`, `Wave3ScaleAndPerformanceTest`. |
| **RNF-012** | **Observabilidade Padrão de Mercado** | Compatível com stack aberta OpenTelemetry (sem vendor lock-in) | Protocolo **OTLP/HTTP** (`/v1/metrics`, `/v1/traces`, `/v1/logs`) + `/actuator/prometheus` + OpenAPI 3 (`/swagger-ui.html`) | `spring-boot-starter-opentelemetry`, `micrometer-registry-prometheus`, `springdoc-openapi`. |
| **RNF-013** | **Resiliência de Integrações** | Falha em endpoint externo de webhook jamais pode degradar `/evaluate` | Desacoplamento total via Outbox durável + timeout por assinatura + backoff exponencial + DLQ | `WebhookOutboxStore`, `WebhookOutboxDispatcher`. |
| **RNF-014** | **Evolução de Schema Segura** | Migrações SQLite devem ser idempotentes e auditáveis | Changelogs versionados em YAML com `preConditions` (`001`..`004`) | **Liquibase** gerenciado em `SqliteDatabaseConfiguration`. |
| **RNF-015** | **Nomenclatura Ubíqua Completa** | Código e contratos de domínio devem usar nomes completos sem abreviações crípticas | Ex.: `STANDARD_DEVIATION`, `AVERAGE`, `MINIMUM`, `MAXIMUM`, `ASCENDING`, `GEO_SPEED_KILOMETERS_PER_HOUR` | Padrão enforçado em enums, DTOs e APIs REST. |

---

## 4. Matriz de Rastreabilidade (Resumo)

| Área | Requisitos | ADRs Relacionados | Testes Principais |
|---|---|---|---|
| Motor Core & Operadores | RF-009..RF-017, RNF-002, RNF-008 | ADR-001, ADR-002 | Suite JUnit + Cucumber (`core/src/test`) |
| Persistência & Cache | RF-001..RF-003, RNF-004, RNF-014 | ADR-003, ADR-004, ADR-005 | `YggdrasilBackendIntegrationTest` |
| Segurança & 4-Eyes | RF-006..RF-008, RF-026..RF-027, RNF-006..RNF-007 | ADR-006 | `SecurityAndDualControlTest` |
| SLA < 1s, Cluster, Shadow & Webhooks | RF-018, RF-024..RF-025, RNF-001, RNF-005, RNF-013 | ADR-004, ADR-008, ADR-009, ADR-010 | `Wave3ScaleAndPerformanceTest` |
| Observabilidade & APM | RF-028..RF-029, RNF-009, RNF-012 | ADR-007 | `YggdrasilBackendIntegrationTest`, `Wave3ScaleAndPerformanceTest` |
