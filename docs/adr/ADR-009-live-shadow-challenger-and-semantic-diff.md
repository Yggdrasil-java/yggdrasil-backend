# ADR-009: Live Shadow Challenger e Difference Report Semântico Pré-Go-Live

- **Status:** Accepted
- **Date:** 2026-12-14
- **Deciders:** Arquitetura Yggdrasil

## Contexto

Promover uma nova versão de regras antifraude para produção envolve alto risco financeiro: uma condição mal ajustada pode gerar falsos positivos em massa (bloqueando clientes legítimos) ou deixar passar fraudes. Simulações históricas ajudam, mas não capturam 100% da distribuição do tráfego real atual.

## Decisão

Combinamos duas barreiras de segurança inspiradas no **IBM Safer Payments**:
1. **Difference Report Semântico (`ModelRevisionDiffer`) + Pre-Go-Live Gate:**
   - Compara revisões por chave semântica (`Rule.id`, `FinalRule.id`, `CounterDefinition.name`, `PrecedentDefinition.name`, `AttributeDefinition.name`, `DecisionDefinition.code`), não por diff textual bruto de JSON.
   - Calcula automaticamente o `RevisionImpactSummary`: se altera lógica de decisão ao vivo, quais novos índices de profiling serão exigidos e quais listas de referência foram adicionadas/removidas.
2. **Live Shadow Challenger (`ShadowDeploymentService`):**
   - Permite vincular uma revisão `CHALLENGER` por `(mandatorId, modelKey)` com taxa de amostragem de `1%` a `100%`.
   - Executa em **Virtual Thread assíncrona** com `EvaluationOptions(false, TraceLevel.NONE)` — nunca grava no `EventStore` nem bloqueia a resposta do `CHAMPION`.
   - Expõe contadores e taxa de divergência (`yggdrasil.shadow.evaluations.total{diverged="true"}`) no Dashboard e no Grafana.

## Alternativas Consideradas

- **Diff textual de JSON bruto:** descartado por produzir ruído quando propriedades são reordenadas e por não identificar impactos operacionais (índices/listas).

## Consequências

- **Positivas:** validação segura de novos modelos em tráfego real antes do go-live e revisões 4-Eyes muito mais rápidas e confiáveis.
- **Negativas / Trade-offs:** avaliações shadow consomem CPU proporcional à taxa de amostragem (mitigado por `TraceLevel.NONE`, amostragem configurável e cache L1 do `CompiledRevision`).
