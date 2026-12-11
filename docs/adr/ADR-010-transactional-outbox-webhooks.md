# ADR-010: Webhooks Assíncronos com Outbox Durável, HMAC-SHA256 e DLQ

- **Status:** Accepted
- **Date:** 2026-12-14
- **Deciders:** Arquitetura Yggdrasil

## Contexto

Quando o Yggdrasil emite uma decisão crítica (ex.: `DECLINE`, `REVIEW`, `CHALLENGE`), sistemas downstream (Case Management, bloqueio de cartão, CRM, SIEM) frequentemente precisam ser notificados automaticamente. Disparar chamadas HTTP diretamente durante `POST /evaluate` acoplaria a disponibilidade e o timeout de terceiros ao SLA < 1s do motor.

## Decisão

Implementamos o padrão **Transactional Outbox** para webhooks outbound:
1. **Configuração por Mandator (`WebhookSubscription`):** URL alvo, filtro opcional por códigos de decisão, timeout, `maxRetries` e segredo opcional HMAC-SHA256.
2. **Enfileiramento sem impacto na latência live (`WebhookService`):** assinaturas ativas ficam em cache L1 por Mandator (0 consultas ao banco se não houver webhooks). Quando uma decisão casa com o filtro, a mensagem `WebhookOutboxMessage` (`PENDING`) é gravada na tabela/coleção `webhook_outbox` fora do caminho crítico.
3. **Dispatcher em Virtual Threads (`WebhookOutboxDispatcher`):**
   - Consome mensagens vencidas (`nextAttemptAt <= now`) via `java.net.http.HttpClient`.
   - Assina o corpo JSON com **HMAC-SHA256** no header `X-Yggdrasil-Signature-256` (`sha256=<hex>`) + headers `X-Yggdrasil-Event-Id`, `X-Yggdrasil-Mandator` e `X-Yggdrasil-Delivery-Id`.
   - Em erro HTTP != 2xx ou timeout, agenda retry com **backoff exponencial** (`min(300s, 2^attempt * 2s)`).
   - Ao esgotar `maxRetries`, move para **`DEAD_LETTER`**, visível na UI e no Grafana (`yggdrasil_webhooks_outbox_dead_letter`), com endpoint e botão de **Reenvio manual** (`POST .../deliveries/{id}/retry`).

## Alternativas Consideradas

- **Fire-and-forget em memória:** descartado porque falhas temporárias de rede ou reinício do container causariam perda silenciosa de alertas antifraude.

## Consequências

- **Positivas:** garantia de entrega *at-least-once* com verificação criptográfica HMAC-SHA256 e isolamento total do SLA de decisão.
- **Negativas / Trade-offs:** receptores devem tratar idempotência usando `X-Yggdrasil-Event-Id` / `X-Yggdrasil-Delivery-Id`.
