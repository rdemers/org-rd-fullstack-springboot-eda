---
name: verify-eda-application
description: Final verification after any change in this repository or a derived application — diff review against AGENTS.md, focused then full tests, frontend typecheck/build, packaging, and a factual report of commands and observed results. Use at the end of every implementation skill or when asked to verify, validate or check whether the project compiles.
---

# Verify and report

## 1. Review the diff

- Confirm the change follows `AGENTS.md`: layering style, security on new endpoints, validation, idempotency/ack rules for Kafka, both translation files, both `schema.sql`.
- Look for leftovers: commented-out code, debug logs, `System.out`, TODOs without owner, unused imports, files in `target/`, `log/`, `.nuxt/`, `static/app/`.

## 2. Run checks — narrowest first

| Change type | Commands (from repository root unless stated) |
|---|---|
| Backend class | `./mvnw -Dtest=<TestClass> test` |
| Cross-cutting backend, Kafka, config | `./mvnw test` |
| Frontend | `cd src/frontend && npm run typecheck` then `npm run build` |
| Packaging / JAR contents | delete `src/main/resources/static/app/.jamstack`, then `./mvnw install -DskipTests` |
| Derived application | all of the above + the residual `rg` scan from `derive-from-template` |

Use `mvnw.cmd` on Windows. If a command cannot run (missing JDK 25 / Node 24, no network to Maven Central or npm), report it as **not run** with the reason; do not substitute a weaker check silently and do not downgrade versions.

## 3. Check behavior against documentation

- Endpoints, roles and status codes match the OpenAPI annotations.
- New topics/consumer groups are documented (name, key, schema, owner, replay).
- New metrics or health indicators are reachable only within the security boundary.

## 4. Report (required format)

```markdown
### Verification
- Files changed: <list>
- Commands run:
  - `<command>` → <PASS | FAIL | NOT RUN (reason)> — <key observed output, e.g. "Tests run: 12, Failures: 0">
- Checks skipped: <list + reason>
- Remaining risks: <list>
```

Never write PASS without having observed the result in this session.

Do not start external infrastructure, reset Kafka offsets, delete Docker resources or alter deployment state unless the user explicitly requests it.
