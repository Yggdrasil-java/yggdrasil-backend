# ADR-003: Persistência Plugável — SQLite (Liquibase) e MongoDB

- **Status:** Accepted
- **Date:** 2026-12-14
- **Deciders:** Arquitetura Yggdrasil

## Contexto

O Yggdrasil precisa atender desde ambientes locais / sidecars Docker com zero infraestrutura externa até clusters horizontais multi-réplica em produção. Além disso, o Flyway 11 removeu o suporte nativo embutido para SQLite em sua distribuição comunitária padrão, gerando atrito no boot.

## Decisão

Implementamos uma camada de persistência 100% plugável via `yggdrasil.storage.database` (`SQLITE` ou `MONGODB`), usando interfaces de domínio (`*Store`) e ativação condicional (`@ConditionalOnProperty`):
1. **SQLite (padrão sidecar):** JDBC leve via `JdbcClient` + `JdbcTemplate.batchUpdate` (sem overhead de Hibernate/JPA), modo WAL + `busy_timeout`, e migrações versionadas idempotentes via **Liquibase** (`db/changelog/changes/001..004-*.yaml`) executadas programaticamente em `SqliteDatabaseConfiguration` (mantendo `spring.liquibase.enabled=false` para não interferir no modo MongoDB).
2. **MongoDB (modo cluster):** driver síncrono oficial (`mongodb-driver-sync`) com `bulkWrite`/`insertMany` e criação automática de índices compostos em `MongoDatabaseConfiguration`.

## Alternativas Consideradas

- **Spring Data JPA + Hibernate + PostgreSQL obrigatório:** descartado por aumentar consumo de RAM no container sidecar, adicionar latência de ORM e exigir banco externo obrigatório para subir localmente.
- **Flyway para SQLite:** substituído por Liquibase devido à compatibilidade nativa com SQLite no Spring Boot 4 sem módulos comerciais.

## Consequências

- **Positivas:** `docker compose up` funciona instantaneamente sem banco externo; migração para cluster MongoDB ocorre apenas por variável de ambiente.
- **Negativas / Trade-offs:** toda nova tabela/entidade requer implementação dupla (`Sqlite*Store` + Liquibase YAML + `Mongo*Store`), garantida como regra de arquitetura.
