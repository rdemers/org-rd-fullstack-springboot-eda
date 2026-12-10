---
name: create-springboot-soa
description: Create a business capability (service) with an explicit boundary, API contract, owned data, transactions, security and failure behavior — thin controller, @Transactional service, View/Request/Response records. Use for a business service, business rule, API consumed by other systems, or a CRUD feature that gains business rules. Not for plain CRUD (create-springboot-web).
---

# Create a business capability (SOA style)

## 1. Define the boundary first

Write down, before editing:

- business capability and responsibility (one sentence);
- owned data and source of truth (tables this service writes);
- consumers (the bundled Nuxt UI, another system) and upstream dependencies;
- synchronous API vs asynchronous integration;
- security boundary and roles;
- consistency and failure expectations (what happens when a dependency is down).

This repository packages several backend capabilities and the Nuxt UI into one JAR. Inside it, a service is limited to **Backend-for-Frontend** responsibilities unless the user explicitly asks for an independently deployable service (see the SOA/BFF note in `README.md`). Do not call a new controller a "service" without defining its contract and boundary.

## 2. Follow the business-capability style

| Layer | Convention | Exemplar |
|---|---|---|
| Controller | `controller/XxxController`, `@RequestMapping("/api")`, `@PreAuthorize`, OpenAPI annotations, `@Valid` input, maps exceptions to statuses; **no repository calls, no rules** | `PipelineController` |
| Contract | Java `record`s in `dto/`: `XxxRequest` (input), `XxxView` / `XxxResponse` (output). Never expose JPA entities. | `RequestView`, `InventoryView`, `LoginRequest`, `MessageResponse` |
| Service | `srv/XxxSrv`, `@Service`, `@Transactional` on public use-case methods, holds the rules, calls repositories/clients | `ProcessorSrv` (transaction + idempotency) |
| Persistence | `dao/XxxRepository`; projections for read views when useful | `InventoryRepository` (`InventoryView`) |
| Remote client (if any) | Adapter class with explicit timeout and retry; failure mapped to a domain exception | — (new) |

Add a `MethodArgumentNotValidException` → 400 handler to `RestExceptionAdvice` if none exists yet, and map domain exceptions explicitly (e.g. 409 for a rule violation, 404 for a missing aggregate).

If the service publishes or consumes events, also apply `create-springboot-producer` / `create-springboot-consumer`. Do not introduce messaging only to make the component "more SOA".

## 3. Quality checks

- controllers thin, rules in the service, entities never in the public contract;
- one transaction per use case; no distributed transaction — use the outbox pattern (`doc/fr/inbox_outbox_patterns.md`) when a DB change and a publication must be consistent;
- timeout, retry and failure behavior documented for each remote call;
- versioning: path or contract version stated when other systems consume the API;
- health and metrics details exposed only within the security boundary (`doc/fr/gouvernance_et_observabilite.md`).

## 4. Tests

- service unit tests with Mockito for each rule (success, rule violated, dependency failure);
- MVC test in the T8xxx band (`AbstractMVC`): success, 400, 401, rule violation status;
- integration test when the transaction boundary is the point of the feature.

See `write-springboot-tests`, then finish with `verify-eda-application`.

## References

- `README.md` — SOA/BFF packaging constraint
- `doc/fr/patrons_persistance_et_transaction.md` — transaction boundaries
- `doc/fr/inbox_outbox_patterns.md` — cross-boundary consistency
- `doc/fr/semantiques_livraison_et_fiabilite.md` — delivery and failure semantics
- `doc/fr/gouvernance_et_observabilite.md` — health and metrics
