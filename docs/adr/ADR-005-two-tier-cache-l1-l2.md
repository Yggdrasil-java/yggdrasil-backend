# ADR-005: Cache em Duas Camadas (L1 JVM + L2 SQLite/Redis/Memory)

- **Status:** Accepted
- **Date:** 2026-12-14
- **Deciders:** Arquitetura Yggdrasil

## Contexto

Recompilar `ModelRevision`, consultar `ReferenceList` ou validar hashes de API Keys no banco de dados durante cada requisição `/evaluate` introduz latência variável e pressão de GC. Em cluster, a promoção de um novo `CHAMPION` ou a alteração de uma lista de bloqueio precisa propagar imediatamente para todas as réplicas.

## Decisão

Estruturamos um cache em duas camadas:
- **L1 (JVM Lock-Free `ConcurrentHashMap`):**
  - `CompiledRevisionCache`: armazena `CompiledRevision` de todos os `CHAMPION` ativos (pré-aquecidos no startup) e cache LRU limitado para Playground/Shadow.
  - `CachedListProvider`: mantém listas de referência com lookup $O(1)$ case-insensitive em RAM.
  - `ApiKeyService`: mantém chaves válidas em cache L1 com TTL configurável (`api-key-cache-time-to-live-seconds`) e evicção imediata na revogação.
- **L2 Plugável (`CacheBackend`):** selecionável via `yggdrasil.storage.cache`:
  - `SQLITE` (`SqliteCacheBackend` — padrão zero-dependência com arquivo dedicado e TTL),
  - `REDIS` (`RedisCacheBackend` via Lettuce com `PSETEX`, `SCAN` e canal **Redis Pub/Sub** `:invalidations` que invalida o L1 de todas as réplicas em tempo real),
  - `MEMORY` (`InMemoryCacheBackend`).

## Alternativas Consideradas

- **Apenas Redis sem L1:** descartado porque desserializar JSON e recompilar árvores/regex em toda avaliação adicionaria vários milissegundos por transação.

## Consequências

- **Positivas:** hit ratio próximo de 100% no hot path, invalidação imediata em cluster quando `cache=REDIS`, métricas de hit/miss/entries expostas no Prometheus e no Dashboard.
- **Negativas / Trade-offs:** exige disciplina de invalidação em todo ponto de escrita (`putChampion`, `evict`, `revoke`, update de lista).
