# ADR-008: Write-Behind Assíncrono e Virtual Threads para SLA < 1s

- **Status:** Accepted
- **Date:** 2026-12-14
- **Deciders:** Arquitetura Yggdrasil

## Contexto

A meta contratual do Yggdrasil é responder **100% das transações `/evaluate/{modelKey}` em menos de 1 segundo** (com alvo operacional de **p99 < 25 ms**). Na análise do caminho crítico inicial, identificamos dois `INSERT` síncronos no banco (`events` e `evaluation_audit`), validação síncrona de API Key em banco e gravação linha-a-linha em lotes — operações que, sob concorrência no SQLite ou picos de latência de rede no MongoDB, poderiam violar o SLA.

## Decisão

Implementamos um pipeline de baixa latência focado em **zero I/O de disco no caminho crítico síncrono**:
1. **RAM primeiro no `HybridEventStore`:** `hotMemoryStore.record(event)` atualiza os índices de profiling em microssegundos antes de qualquer escrita em disco.
2. **`AsyncWriteBehindPersistencePipeline`:** duas filas limitadas (`ArrayBlockingQueue`) drenadas por uma Virtual Thread dedicada em lotes (`JdbcTemplate.batchUpdate` no SQLite / `bulkWrite` e `insertMany` no MongoDB) a cada `25 ms` ou `100` registros, com:
   - **Backpressure seguro:** se a fila encher, faz fallback síncrono imediato (nenhum evento é descartado silenciosamente) e incrementa `backpressureFallbackCount`;
   - **Graceful shutdown:** `@PreDestroy` drena completamente as filas antes de encerrar;
   - **Consistência em leitura histórica:** `findByTimeRange` aciona `flushNow()` antes de consultar o arquivo frio.
3. **Cache L1 para API Keys e Playground:** `ApiKeyService` valida hashes em RAM com `touchLastUsed` assíncrono; `CompiledRevisionCache.getOrCompileRevision` evita recompilação repetida.
4. **Visibilidade de SLA por resposta:** `EvaluationController` retorna `X-Yggdrasil-Latency-Us`, `X-Yggdrasil-Sla-Limit-Ms` e `X-Yggdrasil-Sla-Status`, e `EngineObservabilityRecorder` contabiliza `yggdrasil.evaluations.sla.breaches.total`.

## Alternativas Consideradas

- **Escrita síncrona obrigatória em toda transação:** mantida como opção configurável (`YGGDRASIL_ASYNC_WRITE_BEHIND=false`) para cenários que exijam durabilidade imediata por requisição ao custo de maior latência p99.

## Consequências

- **Positivas:** latência live típica de **1–5 ms** (folga de 200x em relação ao SLA de 1s) e throughput ordens de grandeza maior no SQLite.
- **Negativas / Trade-offs:** janela máxima de ~25 ms de dados apenas em RAM em caso de queda abrupta (`SIGKILL`) do container quando `async-write-behind=true`.
