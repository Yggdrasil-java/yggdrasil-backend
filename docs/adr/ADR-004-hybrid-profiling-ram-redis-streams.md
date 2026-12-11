# ADR-004: Profiling Comportamental Híbrido em RAM + Replicação via Redis Streams

- **Status:** Accepted
- **Date:** 2026-12-14
- **Deciders:** Arquitetura Yggdrasil

## Contexto

Regras antifraude dependem de agregações em janelas deslizantes (*Counters* como `SUM`, `COUNT`, `STANDARD_DEVIATION`, `PERCENTILE_95`, `DISTINCT_COUNT`) e comparações com o evento anterior (*Precedents* como `GEO_SPEED_KILOMETERS_PER_HOUR`). Consultar o banco de dados em disco para cada transação inviabiliza latência sub-milissegundo e gera gargalos de I/O. Em modo cluster com múltiplas réplicas, porém, cada nó precisa enxergar eventos processados pelos nós pares.

## Decisão

Adotamos o modelo híbrido inspirado no **IBM Safer Payments** em `HybridEventStore`:
1. **Leitura sempre em RAM (`InMemoryEventStore`):** índices compostos `(mandatorId, indexFields)` com `RetentionPolicy` (TTL em dias + limite máximo de eventos por Mandator) e coalescência de consultas em lote (`findBatch`).
2. **Hidratação no startup:** `@PostConstruct` carrega a janela quente (`hot-window-days`) do `EventArchiveStore` (SQLite/MongoDB).
3. **Replicação em cluster via Redis Streams (`RedisStreamsEventReplicationBridge`):** quando `yggdrasil.profiling.redis-event-replication-enabled=true`, cada evento gravado é publicado de forma assíncrona via Lettuce `XADD` (`MAXLEN ~`) contendo `originNodeId`. Uma Virtual Thread por réplica consome via `XREAD BLOCK`, ignora eventos do próprio `nodeId` e aplica `ingestReplicatedEvent(event)` diretamente na RAM local sem re-persistir no banco.

## Alternativas Consideradas

- **Consultar Redis/Mongo diretamente para calcular Counters:** descartado porque agregações filtradas complexas (ex.: `PERCENTILE_95` ou `DISTINCT_COUNT` com filtro booleano dinâmico) exigiriam múltiplos roundtrips de rede ou scripts Lua rígidos por transação.
- **Kafka obrigatório:** descartado para evitar peso operacional quando o Redis já está presente no modo cluster.

## Consequências

- **Positivas:** leitura de Counters/Precedents em microssegundos mesmo em cluster; zero dependência de Redis em modo sidecar (`NoOpEventReplicationBridge`).
- **Negativas / Trade-offs:** consistência eventual de poucos milissegundos entre réplicas em tráfego concorrente da mesma chave; requer dimensionamento adequado de `max-events-in-memory-per-mandator`.
