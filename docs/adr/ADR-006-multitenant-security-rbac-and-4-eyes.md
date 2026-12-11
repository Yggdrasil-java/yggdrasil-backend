# ADR-006: Segurança Multi-Tenant (API Keys + OIDC/JWT RBAC) e Governança 4-Eyes

- **Status:** Accepted
- **Date:** 2026-12-14
- **Deciders:** Arquitetura Yggdrasil

## Contexto

Em ambientes financeiros e antifraude, a superfície de ataque e os requisitos de compliance (PCI-DSS, BACEN, SOC2) exigem duas garantias distintas:
1. **Isolamento estrito de runtime:** aplicações chamadoras só podem avaliar eventos do seu próprio `Mandator`, sem acesso a rotas administrativas ou a outros tenants.
2. **Segregação de funções (4-Eyes / Dual-Control):** quem escreve uma regra de fraude em produção não deve poder promovê-la sozinho sem revisão de um segundo par.
Ao mesmo tempo, desenvolvedores rodando o container localmente precisam de experiência fluida sem obrigatoriedade de subir um Keycloak antes da primeira execução.

## Decisão

Implementamos um filtro dedicado (`YggdrasilSecurityFilter`) + fluxo de aprovação de 2 etapas:
1. **Runtime (`/evaluate`):** autenticação via header `X-API-Key` (prefixo `ygg_`, armazenada apenas em hash SHA-256 via `ApiKeyHasher`), rigidamente vinculada a 1 `mandatorId`. API Keys são bloqueadas em qualquer rota administrativa (`403`).
2. **Admin/UI:** autenticação via **Bearer JWT** validado nativamente por `JwtTokenVerifier` (suporta **RS256 via OIDC JWKS discovery** ou **HS256** por segredo compartilhado) mapeado para 4 papéis (`VIEWER`, `AUTHOR`, `APPROVER`, `ADMIN`).
3. **Toggle Dev (`yggdrasil.security.enabled=false`):** permite uso imediato local com seletor de persona na UI (`X-Yggdrasil-Actor`) para testar aprovação 4-Eyes entre usuários diferentes (`test-author` vs `test-approver`).
4. **4-Eyes configurável por Mandator (`dualControlEnabled`):** submete `CHALLENGER` → `PENDING_APPROVAL` (`PromotionRequest`) e bloqueia auto-aprovação com `403 AccessDeniedException`. **Rollback emergencial** permanece direto para `APPROVER`/`ADMIN`.

## Alternativas Consideradas

- **Spring Security completo com sessões/OAuth2 client acoplado:** evitado para manter o container leve (~145 MB), sem dependências pesadas e com erros padronizados RFC-7807 (`ProblemDetail`) controlados diretamente.

## Consequências

- **Positivas:** zero atrito em dev, segurança production-ready com qualquer provedor OIDC (Keycloak, Auth0, Entra ID, Okta), conformidade real com 4-Eyes.
- **Negativas / Trade-offs:** em produção, exige configurar `YGGDRASIL_SECURITY_ENABLED=true` e `YGGDRASIL_JWT_ISSUER_URI` (ou `YGGDRASIL_JWT_SECRET`).
