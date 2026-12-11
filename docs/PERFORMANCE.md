# Yggdrasil — Engenharia de Performance & SLA (< 1s)

## 1. Contrato de SLA & Orçamento de Latência (*Latency Budget*)

O contrato rígido do Yggdrasil é responder **100% das avaliações síncronas (`POST /api/v1/mandators/{id}/evaluate/{modelKey}`) em menos de 1.000 ms (1 segundo)**, mantendo um alvo operacional interno de **p99 < 25 ms** e **p50 < 3 ms**.

| Etapa do Pipeline `/evaluate` | Caminho | Orçamento Alvo (p99) | Técnica Aplicada |
|---|---|---:|---|
| 1. Parse HTTP + Jackson 3 | Síncrono | < 1,0 ms | Virtual Threads + JSON direto |
| 2. Autenticação `X-API-Key` | Síncrono | < 0,1 ms | Hash SHA-256 + **Cache L1 em RAM** (`ApiKeyService`) + `touchLastUsed` assíncrono |
| 3. Lookup `CompiledRevision` | Síncrono | < 0,05 ms | **L1 `ConcurrentHashMap`** pré-aquecido (`CompiledRevisionCache`) |
| 4. Profiling (`Counters` + `Precedents`) | Síncrono | < 1,5 ms | `InMemoryEventStore` com índices compostos + chamada única `findBatch` |
| 5. Avaliação de Regras + Final Rules | Síncrono | < 1,0 ms | `CompiledRevision` (regras ordenadas, caminhos pré-parseados, regex cache, listas $O(1)$) |
| 6. Atualização de RAM + Enfileiramento | Síncrono | < 0,3 ms | `hotMemoryStore.record` + `ArrayBlockingQueue.offer` (`AsyncWriteBehindPersistencePipeline`) |
| 7. Serialização de Resposta + Headers SLA | Síncrono | < 0,5 ms | `TraceLevel.MATCHED_ONLY` ou `NONE` em produção |
| **Total Síncrono Estimado (p99)** | **Crítico** | **< 5–25 ms** | **Folga de 40x a 200x sobre o SLA de 1.000 ms** |
| Persistência em Disco (`events` + `audit`) | Assíncrono | Fora do SLA | Batch SQLite `batchUpdate` / Mongo `bulkWrite` a cada 25 ms |
| Replicação Redis Streams (`XADD`) | Assíncrono | Fora do SLA | Lettuce `async().xadd(...)` |
| Live Shadow Challenger | Assíncrono | Fora do SLA | Virtual Thread dedicada com `TraceLevel.NONE` |
| Webhooks Outbox + HTTP | Assíncrono | Fora do SLA | Virtual Thread `WebhookOutboxDispatcher` com backoff exponencial |

---

## 2. Headers & Métricas de SLA em Produção

Toda resposta de `POST /api/v1/mandators/{mandatorId}/evaluate/{modelKey}` expõe:
- `X-Yggdrasil-Latency-Us`: latência total medida no controller (em microssegundos).
- `X-Yggdrasil-Sla-Limit-Ms`: limite configurado em `yggdrasil.performance.sla-max-evaluation-ms` (padrão `1000`).
- `X-Yggdrasil-Sla-Status`: `WITHIN_SLA` ou `BREACHED`.

### Métricas Prometheus / OpenTelemetry Chave
- `yggdrasil_evaluations_duration_seconds_bucket`: histograma para cálculo de `p50`, `p95`, `p99`.
- `yggdrasil_evaluations_sla_breaches_total`: contador de violações de SLA (alerta vermelho imediato no Grafana).
- `yggdrasil_writebehind_events_pending` e `yggdrasil_writebehind_audits_pending`: profundidade das filas assíncronas.
- `yggdrasil_shadow_evaluations_total{diverged="true"}`: taxa de divergência do Challenger em shadow.
- `yggdrasil_webhooks_outbox_dead_letter`: mensagens na Dead Letter Queue (DLQ).

---

## 3. Guia de Tuning por Cenário

### 3.1 Sidecar de Baixo Footprint (Docker 512 MB RAM)
- `YGGDRASIL_DATABASE_PROVIDER=SQLITE`
- `YGGDRASIL_CACHE_PROVIDER=SQLITE`
- `YGGDRASIL_ASYNC_WRITE_BEHIND=true`
- `YGGDRASIL_AUDIT_TRACE_POLICY=ALERTS_ONLY` (reduz I/O de disco e tamanho do arquivo SQLite em até 90%)
- Em tráfego alto de produção, enviar `?traceLevel=NONE` ou `MATCHED_ONLY` no `/evaluate`.

### 3.2 Cluster de Alta Vazão (Multi-Réplica)
- `YGGDRASIL_DATABASE_PROVIDER=MONGODB`
- `YGGDRASIL_CACHE_PROVIDER=REDIS`
- `YGGDRASIL_REDIS_EVENT_REPLICATION=true`
- Aumentar `YGGDRASIL_WRITE_BEHIND_QUEUE_CAPACITY=50000` e `YGGDRASIL_WRITE_BEHIND_BATCH_SIZE=250`.
- Monitorar `yggdrasil_writebehind_events_pending` e `jvm_memory_used_bytes` no painel **Yggdrasil APM** (`http://localhost:3000`).
