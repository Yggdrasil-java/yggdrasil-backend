# Yggdrasil — Runbook Operacional

Guia prático de operação diária, diagnóstico de incidentes e recuperação para equipes de SRE e Engenharia de Fraude.

---

## 1. Inicialização & Verificação de Saúde

```bash
# Modo padrão (SQLite + LGTM)
docker compose up -d

# Modo cluster (MongoDB + Redis + Redis Streams Replication + LGTM)
YGGDRASIL_DATABASE_PROVIDER=MONGODB \
YGGDRASIL_CACHE_PROVIDER=REDIS \
YGGDRASIL_REDIS_EVENT_REPLICATION=true \
docker compose --profile mongodb --profile redis up -d
```

**Endpoints de diagnóstico rápido:**
- Health Check: `GET http://localhost:8080/actuator/health`
- Overview consolidado: `GET http://localhost:8080/api/v1/observability/overview`
- Métricas Prometheus: `GET http://localhost:8080/actuator/prometheus`
- Grafana APM (Home): `http://localhost:3000`
- Swagger / OpenAPI: `http://localhost:8080/swagger-ui.html`

---

## 2. Playbooks de Incidente

### Incidente A — Falso Positivo em Massa Após Novo Go-Live
1. Acesse **Revisões & Regras** → aba **Governança** (ou via API).
2. Localize a revisão `ARCHIVED` anterior e clique em **Rollback** (`POST /api/v1/mandators/{id}/revisions/{oldId}/rollback`).
3. O rollback atualiza o L1 imediatamente e envia broadcast de invalidação via Redis Pub/Sub para todas as réplicas em cluster.
4. Valide no **Dashboard** a queda imediata da taxa de `DECLINE`/`REVIEW`.

### Incidente B — Aumento de Latência ou Violação de SLA (`X-Yggdrasil-Sla-Status: BREACHED`)
1. Abra o **Grafana APM** (`http://localhost:3000`) e verifique o painel **Top Regras (Latência)** e **Traces Recentes (Tempo)**.
2. Verifique se o cliente está enviando `traceLevel=FULL` em tráfego de produção — recomenda-se `MATCHED_ONLY` ou `NONE`.
3. Verifique no Dashboard o card **SLA Budget / Write-Behind**:
   - Se `Filas pendentes` estiver crescendo ou `Fallback backpressure > 0`, o disco/banco está saturado.
   - Em SQLite, altere `YGGDRASIL_AUDIT_TRACE_POLICY=ALERTS_ONLY` (ou `NEVER`) e considere migrar para `MONGODB + REDIS`.
4. Verifique regexes complexas ou Counters com janelas excessivamente longas nas regras de maior latência média.

### Incidente C — Acúmulo na Dead Letter Queue (DLQ) de Webhooks
1. No Dashboard, observe o card **Webhook Outbox** (`DLQ > 0`) ou no Grafana (`yggdrasil_webhooks_outbox_dead_letter`).
2. Abra **Mandators** → selecione o Mandator → seção **Webhooks Outbound & Outbox**.
3. Inspecione `lastHttpStatus` e `lastError` das entregas `DEAD_LETTER`.
4. Após normalização do serviço downstream, clique em **Reenviar** (`POST /api/v1/mandators/{id}/webhooks/deliveries/{deliveryId}/retry`).

### Incidente D — Divergência Inesperada no Live Shadow Challenger
1. Verifique o card **Live Shadow Challenger** no Dashboard (`% div`).
2. Use a página **Simulações** com o mesmo `Challenger` sobre eventos recentes da janela para inspecionar quais regras específicas dispararam diferente no `SimulationEventDiff`.
3. Ajuste ou desative o Shadow na aba **Governança** de **Revisões & Regras** antes de solicitar a promoção 4-Eyes.

### Incidente E — Vazamento ou Suspeita de Comprometimento de API Key
1. Acesse **Mandators** → **API Keys** e clique em **Revogar** na chave comprometida (`DELETE /api/v1/mandators/{id}/api-keys/{keyId}`).
2. A revogação invalida o cache L1 imediatamente e passa a responder `401 Unauthorized`.
3. Gere uma nova chave e atualize o secret da aplicação cliente.
