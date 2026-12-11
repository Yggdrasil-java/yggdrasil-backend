# ADR-007: Observabilidade Nativa via OpenTelemetry OTLP e Stack Grafana LGTM

- **Status:** Accepted
- **Date:** 2026-12-14
- **Deciders:** Arquitetura Yggdrasil

## Contexto

Um motor de decisão em tempo real sem observabilidade vira uma caixa-preta: times precisam acompanhar simultaneamente **latência p50/p95/p99**, **SLA (< 1s)**, **Apdex**, **taxa de disparos por regra**, **divergência de Shadow**, **saúde da JVM/ZGC**, **traces distribuídos** e **logs correlacionados**.

## Decisão

Adotamos observabilidade dupla complementar:
1. **Stack Aberta OpenTelemetry + Grafana LGTM (`grafana/otel-lgtm:latest`):**
   - `spring-boot-starter-opentelemetry` (nativo do Spring Boot 4) exporta **Métricas, Traces e Logs** via OTLP/HTTP (`/v1/metrics`, `/v1/traces`, `/v1/logs`).
   - `micrometer-registry-prometheus` mantém `/actuator/prometheus` disponível para scrapers externos.
   - Spans customizados (`yggdrasil.evaluation.live`, `batch`, `playground`) com correlação `traceId`/`spanId` nos logs.
   - **3 dashboards pré-provisionados** em `observability/grafana/dashboards/`:
     - `yggdrasil-apm.json` (Home padrão: Apdex, método RED, heatmap, Tempo traces, Loki logs, saturação JVM),
     - `yggdrasil-engine-overview.json` (Throughput por decisão, p50/p95/p99, Top Regras, SLA Breaches, Shadow Divergence, Write-Behind Queue, Webhook DLQ),
     - `yggdrasil-jvm-runtime.json`.
2. **Console Operacional Embutido (`EngineObservabilityRecorder` + `/api/v1/observability/overview`):**
   - Coletor **lock-free** (`LongAdder`, ring buffer de latência `LatencyWindowBuffer`, buckets por minuto) alimentando o Dashboard Angular em uma única chamada HTTP sem precisar abrir o Grafana para diagnósticos rápidos.

## Alternativas Consideradas

- **Agentes proprietários de APM (Datadog/New Relic/Dynatrace):** descartados para evitar vendor lock-in e permitir subir tudo localmente com `docker compose up`.

## Consequências

- **Positivas:** APM completo "out-of-the-box" em 1 container LGTM, padrão OpenTelemetry portável para qualquer coletor corporativo.
- **Negativas / Trade-offs:** container `lgtm` consome até ~1 GB de RAM em ambiente local (isolado com `mem_limit: 1g`, independente do container `yggdrasil` limitado a `512m`).
