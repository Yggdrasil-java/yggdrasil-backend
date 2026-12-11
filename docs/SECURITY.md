# Yggdrasil — Guia de Segurança, RBAC e Compliance

## 1. Modelo de Autenticação & Isolamento

O Yggdrasil separa rigidamente **tráfego de decisão em tempo real** de **operações administrativas e de autoria**:

| Superfície | Mecanismo | Cabeçalho | Escopo |
|---|---|---|---|
| Runtime (`/api/v1/mandators/{id}/evaluate/**`) | **API Key por Mandator** (ou JWT válido) | `X-API-Key: ygg_...` | Isolado exclusivamente ao `{mandatorId}` proprietário da chave. Bloqueado (`403`) em rotas admin/autoria. |
| Admin / Autoria / Simulação / Observabilidade | **OIDC / JWT** (RS256 via JWKS ou HS256) | `Authorization: Bearer <token>` | Validado contra a matriz RBAC (`VIEWER`, `AUTHOR`, `APPROVER`, `ADMIN`). |

> **Modo Desenvolvimento (`YGGDRASIL_SECURITY_ENABLED=false`):** ativo por padrão em ambiente local/teste. Permite alternar a persona ativa na barra superior da UI (`X-Yggdrasil-Actor`: `local-admin`, `test-author`, `test-approver`) para exercitar o fluxo 4-Eyes sem precisar subir um provedor OIDC. **Em produção, defina obrigatoriamente `YGGDRASIL_SECURITY_ENABLED=true`.**

---

## 2. Matriz RBAC

| Rota / Ação | `API Key` | `VIEWER` | `AUTHOR` | `APPROVER` | `ADMIN` |
|---|:---:|:---:|:---:|:---:|:---:|
| `POST /evaluate/{modelKey}` (próprio Mandator) | ✅ | ✅ | ✅ | ✅ | ✅ |
| `POST /evaluate/{modelKey}` (outro Mandator) | ❌ `403` | ✅ | ✅ | ✅ | ✅ |
| `GET` (Revisões, Listas, Histórico, Auditoria, Diff, Observability) | ❌ `403` | ✅ | ✅ | ✅ | ✅ |
| `POST` Dry-Run (`playground`, `simulations`, `events/search`, `validate`) | ❌ `403` | ✅ | ✅ | ✅ | ✅ |
| Criar/Editar `CHALLENGER`, Listas, Shadow, `request-promotion` | ❌ `403` | ❌ `403` | ✅ | ❌ `403` | ✅ |
| `approve-promotion`, `reject-promotion`, `promote`, `rollback` | ❌ `403` | ❌ `403` | ❌ `403` | ✅ | ✅ |
| Mandators (`PUT`/`DELETE`), API Keys, Webhooks (mutações), Cache Purge, Reset Metrics | ❌ `403` | ❌ `403` | ❌ `403` | ❌ `403` | ✅ |

---

## 3. Segregação de Funções (4-Eyes / Dual-Control)

Quando `dualControlEnabled=true` no Mandator:
1. O `AUTHOR` revisa o **Pre-Go-Live Change Report** e chama `POST .../request-promotion` (`CHALLENGER` → `PENDING_APPROVAL`).
2. Um **segundo usuário distinto** (`reviewedBy != requestedBy`) com papel `APPROVER` ou `ADMIN` chama `POST .../approve-promotion`.
3. Tentativa de auto-aprovação retorna **`403 Forbidden`** (RFC-7807 `ProblemDetail`) e não altera o estado da revisão.
4. Em incidente crítico, **`POST .../rollback`** permanece disponível diretamente para `APPROVER` ou `ADMIN` restaurar a versão anterior em segundos.

---

## 4. Proteção de Credenciais & Assinatura de Webhooks

- **API Keys:** geradas com `SecureRandom` (32 bytes, prefixo `ygg_`). O banco armazena **apenas o hash SHA-256** (`key_hash`) e os 12 primeiros caracteres (`key_prefix`) para identificação visual.
- **Webhooks HMAC-SHA256:** quando `signingSecret` é configurado, cada entrega inclui o cabeçalho `X-Yggdrasil-Signature-256: sha256=<hex>`. O receptor deve recalcular `HMAC_SHA256(signingSecret, rawBody)` e comparar em tempo constante (*constant-time comparison*) antes de processar o alerta.
- **Proteção contra Regras Abusivas:** `ModelRevisionValidator` limita a profundidade máxima da árvore lógica (`16` níveis) para evitar `StackOverflowError`.

---

## 5. Checklist de Hardening para Produção

- [ ] Definir `YGGDRASIL_SECURITY_ENABLED=true`.
- [ ] Configurar `YGGDRASIL_JWT_ISSUER_URI` apontando para o provedor OIDC corporativo (preferível a `HS256`).
- [ ] Ativar `dualControlEnabled=true` nos Mandators de produção.
- [ ] Emitir uma `X-API-Key` dedicada por aplicação cliente e rotacionar periodicamente.
- [ ] Configurar `signingSecret` em todas as assinaturas de Webhook e exigir HTTPS no `targetUrl`.
- [ ] Restringir `YGGDRASIL_BIND_ADDRESS` / ingress TLS na frente da porta `8080` e proteger a porta `3000` (Grafana) na rede interna.
