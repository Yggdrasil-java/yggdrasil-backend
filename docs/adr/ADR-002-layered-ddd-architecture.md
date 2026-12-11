# ADR-002: Arquitetura DDD em Camadas sem Tipos Aninhados

- **Status:** Accepted
- **Date:** 2026-12-14
- **Deciders:** Arquitetura Yggdrasil

## Contexto

Durante a evolução inicial, a organização por *feature folders* gerou dezenas de diretórios contendo apenas 1 arquivo cada e classes agregando múltiplos `record` aninhados internamente, prejudicando navegação em IDE, reuso de DTOs e clareza das fronteiras entre domínio e infraestrutura.

## Decisão

Padronizamos toda a base de código em **DDD em Camadas** com regra estrita de **um tipo público top-level por arquivo** (sem `record`/`class` aninhados no `backend/src`, exceto `.Builder` fluentes no `core`) e **nomenclatura ubíqua completa** (sem abreviações em enums/contratos):
- **Backend (4 camadas):** `domain/` (portas, modelos e exceções), `application/` (serviços de aplicação), `api/` + `api/dto/` (controllers e contratos REST), `infrastructure/` (`cache/`, `configuration/` + `properties/`, `observability/`, `persistence/` + `sqlite/` + `mongo/`, `security/`).
- **Frontend Angular (5 camadas):** `domain/`, `application/` (Signals Facades), `infrastructure/` (HTTP Gateways + Interceptors), `ui/components/`, `ui/pages/`.

## Alternativas Consideradas

- **Vertical Slices / Feature Folders rígidos:** descartado porque, em projetos de médio porte com entidades compartilhadas (`Mandator`, `ModelRevision`, `EvaluationResult`), produziu excesso de pastas de 1 arquivo e importações cruzadas.

## Consequências

- **Positivas:** descoberta imediata de qualquer contrato, paridade visual entre backend e frontend, facilidade para dividir o projeto em 3 repositórios independentes (`core`, `backend`, `frontend`).
- **Negativas / Trade-offs:** pastas de camada ficam com mais arquivos planos (mitigado por convenção de nomes consistente: `Sqlite*Store`, `Mongo*Store`, `*Service`, `*Controller`, `*Facade`).
