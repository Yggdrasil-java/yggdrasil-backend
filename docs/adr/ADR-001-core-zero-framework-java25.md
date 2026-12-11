# ADR-001: Motor `yggdrasil-core` Zero-Framework em Java 25

- **Status:** Accepted
- **Date:** 2026-12-14
- **Deciders:** Arquitetura Yggdrasil

## Contexto

Motores de decisão em tempo real (como IBM Safer Payments, Drools e OPA) frequentemente precisam ser executados em dois contextos distintos:
1. Como um **sidecar HTTP containerizado** com UI administrativa, persistência e observabilidade;
2. Como uma **biblioteca Java embarcada** dentro de serviços de altíssima vazão (ex.: processadores ISO-8583 / PIX) sem herdar Spring, Jakarta EE, drivers JDBC ou contêineres web.

## Decisão

Isolamos todo o motor de regras, profiling comportamental, validação, governança, diff semântico e simulação no módulo Maven independente `yggdrasil-core`:
- **Linguagem:** Java 25 (`release 25`), aproveitando *Records*, *Pattern Matching*, *Sealed Types* e **Virtual Threads** (`Executors.newVirtualThreadPerTaskExecutor()`).
- **Dependências de runtime:** apenas Jackson 3 para serialização/desserialização de modelos (`ModelSerializer`). Zero dependências de Spring, Servlet, JDBC ou Netty.
- **Pré-compilação:** `CompiledRevision` pré-ordena regras/finalRules, pré-parseia caminhos de fatos e mantém cache limitado de `Pattern` regex para evitar alocações por transação.
- **BDD em escopo de teste:** Cucumber BDD em português (`scope=test`) garante especificações executáveis sem vazar para o artefato de produção.

## Alternativas Consideradas

- **Embutir o motor diretamente no Spring Boot:** descartado por acoplar lógica de domínio a anotações Spring e impedir reutilização embarcada leve.
- **Usar engine de script externa (Groovy/JS/SpEL):** descartado pela latência de interpretação/JIT imprevisível, superfície de segurança RCE e dificuldade de construir editores visuais e diffs semânticos.

## Consequências

- **Positivas:** latência sub-milissegundo no core, testes unitários/BDD extremamente rápidos, fácil publicação como biblioteca Maven independente (`yggdrasil-core`).
- **Negativas / Trade-offs:** exige disciplina explícita de injeção de portas (`EventStore`, `ReferenceListProvider`) no módulo `backend`.
