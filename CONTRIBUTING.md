# Contributing to Yggdrasil

Thank you for your interest in contributing to **Yggdrasil**!

## Development Workflow

1. Fork the repository and create a branch from `main` (`feat/<topic>`, `fix/<topic>`, `docs/<topic>`).
2. Follow [Conventional Commits](https://www.conventionalcommits.org/) (`feat:`, `fix:`, `perf:`, `refactor:`, `test:`, `docs:`, `ops:`, `chore:`).
3. Ensure all automated tests, linters, and build checks pass locally before opening a Pull Request.
4. Keep commits focused, atomic, and signed when possible (`git commit -S`).

## Architecture Principles

- **Clean DDD Boundaries**: keep domain models free of infrastructure concerns.
- **Full Descriptive Names**: avoid cryptic abbreviations in APIs, enums, and domain types.
- **Virtual Threads Friendly**: avoid blocking locks (`synchronized`) on hot evaluation paths.
- **SLA < 1s**: evaluate latency and allocation impact on critical decision paths.
