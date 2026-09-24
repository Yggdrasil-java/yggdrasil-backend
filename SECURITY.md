# Security Policy

## Supported Versions

| Version | Supported |
| --- | --- |
| `1.x` | Yes |
| `< 1.0` | No |

## Reporting a Vulnerability

Please **do not** open a public GitHub issue for security vulnerabilities.

Instead, report privately via GitHub Security Advisories on the affected repository or email `matheusjfa@outlook.com` with:

- Affected repository and version/commit
- Reproduction steps or proof of concept
- Potential security impact

You will receive an acknowledgment within 48 hours and a remediation timeline once triaged.

## Built-in Security Controls

- Salted `PBKDF2WithHmacSHA256` (120,000 iterations) password hashing
- Signed `HS256` / OIDC `RS256` JWT verification with RBAC (`ADMIN`, `APPROVER`, `AUTHOR`, `VIEWER`)
- Mandator-scoped runtime `X-API-Key` SHA-256 hashing & Dual-Control (4-Eyes) governance
- HMAC-SHA256 signed outbound webhooks with transactional outbox
