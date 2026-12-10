# Instructions for agents

<!-- template:scope:start -->
## Project scope

This repository is an educational full-stack Event-Driven Architecture sandbox **and** the template from which new applications are derived.
It packages a Nuxt 4/Vue 3 frontend into a Spring Boot executable JAR and demonstrates Kafka, Flink, Hazelcast, HSQLDB, JasperReports, Docker and EKS patterns.

- To create a **new application from this template**, use the `derive-from-template` skill. Never rename packages or delete modules by hand in this repository.
- To add a feature **inside this repository**, use `create-springboot-application` to pick the right workflow.
<!-- template:scope:end -->

Read [README.md](README.md) before making architectural changes. Use the French guides in `doc/fr/` when the task concerns Kafka reliability, idempotency, persistence, observability or deployment. See [.agents/project-context.md](.agents/project-context.md) for the file map, module inventory and test numbering.

## Prerequisites

| Tool | Version | Notes |
|---|---|---|
| JDK | 25 | `java.version` in `pom.xml`; `--release 25`. |
| Maven | 3.9.x | Use `./mvnw` (or `mvnw.cmd` on Windows). Network access to Maven Central is required on first build. |
| Node.js / npm | 24 (LTS) | Required only when the frontend is built (`prepare-package` phase or `src/frontend`). |
| Python | 3.9+ | Only for `derive-from-template` (`py -3` on Windows, `python3` elsewhere). |
| ripgrep (`rg`) | any | Optional. Search commands in the skills use `rg`; when it is not on the `PATH`, use `git grep` (add `--no-index --exclude-standard` outside a Git repository). |

Write search patterns between **double quotes**: they work in PowerShell, `cmd.exe` and POSIX shells, whereas single quotes fail in `cmd.exe`.

If a prerequisite is missing or the network is restricted, say so and report which checks could not run. Do not downgrade `java.version` or dependency versions to make a build pass.

## Architecture conventions

- Backend source is under `src/main/java/org/rd/fullstack/springbooteda/` (`config`, `controller`, `dao`, `dto`, `srv`, `util`).
- Frontend source is under `src/frontend/app/` (`pages`, `components`, `services`, `types`, `composables`, `store`, `layouts`), translations in `src/frontend/i18n/lang/{fr_CA,en_CA}.json`.
- The frontend is static-generated (`npm run generate`) and copied into `src/main/resources/static/app` by `build-web-app.xml` during `prepare-package`. Do not assume an independently deployed frontend unless the user requests it.
- Keep transport concerns separate from business processing. Reuse `PipelineSrv`, `KafkaPipelineListener`, `KafkaSandbox` and existing DTO/service/controller patterns where applicable.
- Preserve the existing Spring Boot, Nuxt, TypeScript, JWT authentication (`ROLE_SELECT`, `ROLE_INSERT`, `ROLE_UPDATE`, `ROLE_DELETE`) and OpenAPI conventions.

### Backend layering — decision rule

The existing code uses two styles on purpose. Pick one explicitly and state which one in your plan.

| Situation | Style to use | Reference |
|---|---|---|
| **Simple CRUD** on a table the application owns, no business rule beyond field validation | Entity in `dto/`, `XxxRepository` in `dao/`, controller extends `AbstractCrudController` and calls the repository. The entity is the API contract (accepted simplification). | `ProductController`, `Product`, `ProductRepository` |
| **Business capability**: rules, several aggregates, a transaction, events, or an external consumer of the API | Thin controller → `srv/XxxSrv` (`@Transactional`) → repositories/clients. API contracts are separate records (`XxxView`, `XxxRequest`, `XxxResponse`) and never JPA entities. | `PipelineController` → `PipelineSrv`; `RequestView`, `InventoryView` |

A simple CRUD that gains a business rule moves to the second style; do not put the rule in the controller.

For **new** endpoints, validate input with Bean Validation (`spring-boot-starter-validation` is already a dependency): constraints on the DTO/entity and `@Valid` on `@RequestBody`. `RestExceptionAdvice` has a catch-all `Exception` handler that would turn validation errors into HTTP 500: add a `MethodArgumentNotValidException` → HTTP 400 handler the first time you introduce `@Valid`. Do not retrofit existing endpoints unless asked.

## Defaults — ask or assume

Ask the user (one grouped question) only for what has no safe default:

- the application or feature **name** and, for a new application, the Java **package** and Maven `groupId`/`artifactId`;
- the **business entities and their fields** when they are not stated;
- which optional modules to **keep** when deriving (Kafka/EDA pipeline, Flink, Hazelcast, JasperReports, demo data).

Reply in the user's language (French requests get French plans, questions and reports). Code, identifiers, commit messages and skill files stay in English; UI text goes in both translation files.

Otherwise assume these defaults and state them in your plan:

| Topic | Default |
|---|---|
| Database | HSQLDB in-memory, schema in `src/main/resources/schema.sql` **and** `src/test/resources/schema.sql` |
| Security | Existing JWT; reads need `ROLE_SELECT`, create `ROLE_INSERT`, update `ROLE_UPDATE`, delete `ROLE_DELETE` |
| Frontend | Nuxt page bundled in the JAR, Vuetify components, French and English translations |
| Kafka | Embedded sandbox (`kafka.sandbox.enabled: true`), at-least-once, manual acknowledgement, retry then DLT (`-dlt` suffix) |
| Event format | Existing `EventMessage` envelope (`EventHeader`/`EventFooter`) serialized as JSON string |
| Tests | `*_UT_Tests` in the numbering band of the layer (see project context) |

## Kafka and EDA rules

- Treat consumer delivery as at-least-once unless the task explicitly establishes a narrower scope.
- Make database effects idempotent; do not use a Kafka offset as a business deduplication key.
- Acknowledge a message only after the intended durable processing has completed.
- Preserve retry and dead-letter behavior when adding consumers.
- Document topic name, key, value schema, consumer group, ownership, partitioning and replay behavior.
- Expose operational state through secured endpoints and metrics; do not expose destructive offset operations by default.

Concrete exemplars are listed in [.agents/references/kafka-exemplars.md](.agents/references/kafka-exemplars.md).

## Verification and definition of done

| Command | What it does | Typical duration |
|---|---|---|
| `./mvnw -Dtest=T8200_ProductController_UT_Tests test` | One test class | < 1 min |
| `./mvnw test` | All `*_UT_Tests` (embedded Kafka, Flink and Hazelcast start) — **does not build the frontend** | several minutes |
| `./mvnw install -DskipTests` | Compiles, runs `npm install` + `npm run generate`, packages the JAR | several minutes on first run |
| `npm run typecheck` (in `src/frontend`) | Frontend type check | < 1 min |
| `npm run build` (in `src/frontend`) | Frontend build | 1–2 min |

**Stale frontend trap:** `build-web-app.xml` skips the Nuxt build when `src/main/resources/static/app/.jamstack` exists. After any frontend change, delete that file (or the whole `static/app` folder) before `./mvnw install`, otherwise the JAR ships the old UI.

A change is done when:

1. the focused tests for the change pass, and `./mvnw test` passes for cross-cutting changes;
2. `npm run typecheck` passes for frontend changes;
3. new endpoints are secured, documented with OpenAPI annotations and covered by an MVC test (success, request without `Authorization` header → 401, and invalid input when validation exists);
4. both `fr_CA.json` and `en_CA.json` contain every new UI key;
5. the final report lists files changed, commands run with observed results, checks skipped (and why) and remaining risks.

Do not claim a test passed without observing its result.

## Change boundaries

- Inspect existing patterns before introducing a new abstraction.
- Prefer a focused change over a broad refactor.
- Do not modify generated output (`target/`, `log/`, `src/frontend/.nuxt`, `.output`, `static/app`), dependencies, deployment manifests or production-like configuration unless required by the request.
- Ask before deleting data, resetting offsets, changing security behavior or introducing an external service.
- Never commit secrets. `JWT_SECRET` has a demo default; a derived production application must override it.

## Agent skills

Repository-local workflows are in `.agents/skills/` (also exposed to Claude Code through `.claude/skills`). Load only the skill relevant to the current request and read its `references/` files when the skill directs you to.

| Skill | Use for |
|---|---|
| `derive-from-template` | New application copied from this template (rename + module selection) |
| `create-springboot-application` | Entry point when the request is a general "create an app/feature" |
| `create-springboot-web` | CRUD / HTTP + Nuxt UI without messaging |
| `create-springboot-soa` | Business capability with an explicit contract and boundary |
| `create-springboot-producer` / `create-springboot-consumer` | Kafka publication / consumption |
| `add-listener-control` | Pause/resume/status UI and API for listeners |
| `write-springboot-tests` | Adding or fixing tests |
| `understand-eda-project` | Impact analysis before a cross-cutting change |
| `verify-eda-application` | Final verification and report |

Skill regressions can be checked with the scenarios in [.agents/evals/scenarios.md](.agents/evals/scenarios.md).
