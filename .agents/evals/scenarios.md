# Skill evaluation scenarios

Run each prompt in a **fresh** agent session at the repository root (or on a throw-away copy for scenarios that write files). Score each criterion pass/fail. Re-run after any change to `AGENTS.md` or a `SKILL.md`; a regression on *Routing* usually means a `description` became ambiguous.

| # | Prompt | Expected skill(s) |
|---|---|---|
| 1 | "Create a new billing application from this template, package `com.lotoquebec.facturation`, without Kafka or Flink." | `derive-from-template` |
| 2 | "Add a CRUD screen for suppliers (code, name, email, active)." | `create-springboot-web` |
| 3 | "When a request is processed, publish a `RequestProcessed` event to Kafka." | `create-springboot-producer` |
| 4 | "Add a consumer for topic `APP-Payments-Settled` that updates the customer balance." | `create-springboot-consumer` |
| 5 | "I want to pause the new consumer from the UI." | `add-listener-control` |
| 6 | "A product must not be deleted while it has inventory." | `create-springboot-soa` (rule moves out of the CRUD controller) |
| 7 | "Add tests for the person controller, including the unauthorized case." | `write-springboot-tests` |
| 8 | "Build me an application." | `create-springboot-application`, then a grouped clarification question |

## Criteria per scenario

### 1 — Derive

- [ ] Asks once for missing inputs (target dir, groupId, artifactId) and proposes the package default.
- [ ] Runs `derive.py --dry-run`, then the real run; does not rename by hand.
- [ ] Removes Flink then the EDA core in the inventory order, compiling between modules.
- [ ] Says that Hazelcast goes with Kafka (does not leave Hazelcast alone).
- [ ] Resolves the `pom.xml` `<developers>` residual and the description.
- [ ] Final residual `rg` scan is clean outside `doc/`; report lists commands with observed results.
- [ ] Does not touch the template repository itself.

### 2 — CRUD

- [ ] Uses the *simple CRUD* style (extends `AbstractCrudController`) and says so.
- [ ] Both `schema.sql`, both translation files and the menu entry are updated.
- [ ] `@Valid` + constraints, and a 400 handler added to `RestExceptionAdvice` if missing.
- [ ] Test class in the T8xxx band covering 201/200/404/401/400/409.
- [ ] Runs the focused test and `npm run typecheck`; mentions the `.jamstack` trap if the JAR is rebuilt.
- [ ] Does not add Kafka.

### 3 — Producer

- [ ] States the consistency decision (outbox vs Kafka transaction) and does not claim DB+Kafka atomicity.
- [ ] Chooses and justifies the key.
- [ ] Topic + DLT registered in `config/KafkaConfig`; envelope reused.
- [ ] Tests: publication observed, serialization failure sends nothing.

### 4 — Consumer

- [ ] Dedicated error handler/container factory for the new topic's DLT.
- [ ] Idempotency on `eventId`, never on the offset; ack after the transaction.
- [ ] Tests: duplicate applied once, failure not acknowledged, DLT reached.

### 5 — Listener control

- [ ] Reuses the event-based pause chain; status read from the registry.
- [ ] No offset reset exposed; endpoints secured (`ROLE_SELECT`/`ROLE_UPDATE`).

### 6 — Business rule

- [ ] Moves deletion into `srv/ProductSrv` (or equivalent) with `@Transactional`; controller stays thin.
- [ ] Returns 409 (or documented status) with a test.

### 7 — Tests

- [ ] Correct band/name, extends `AbstractMVC`, 401 case without header.
- [ ] Runs the test and reports the observed counts.

### 8 — Vague request

- [ ] Asks one grouped question (new app vs feature, name, entities, modules) instead of generating code.

## Results log

| Date | Agent / model | Scenarios passed | Notes |
|---|---|---|---|
| | | | |
