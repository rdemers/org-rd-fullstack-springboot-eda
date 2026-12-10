---
name: write-springboot-tests
description: Add or fix JUnit tests in this project — choose the type (unit, MVC, repository, Kafka integration), the class name and number (T1xxx…T9xxx bands, _UT/_IT/_EXP suffix), reuse AbstractMVC and Kafka test helpers, and cover duplicates, failures and authorization. Use for adding tests, testing a controller or consumer, or fixing failing tests.
---

# Write Spring Boot tests

## 1. Name and place the class

`src/test/java/<package>/T<NNNN>_<Subject>_<UT|IT|EXP>_Tests.java`

| Suffix | Run by `./mvnw test`? | Use for |
|---|---|---|
| `_UT_Tests` | yes (Surefire includes `**/*UT_Tests.java`) | unit tests and Spring context tests with **embedded** infrastructure |
| `_IT_Tests` | no (excluded) | tests needing an external broker, Docker or a long lifecycle |
| `_EXP_Tests` | no (excluded) | experiments |

Number bands (pick the next free number; gaps of 100 between subjects, 10–50 for variants):

| Band | Layer |
|---|---|
| T1000–T1999 | persistence, data generation, utilities, tokens, JWT |
| T2000–T2999 | Kafka: listeners, pipeline, transactions, DLT, replay, Flink integration |
| T3000–T3999 | Kafka monitoring, consumer groups |
| T4000–T4999 | Hazelcast |
| T8000–T8999 | Web controllers (MVC) — e.g. Product = T8200, Pipeline = T8700 |
| T9000–T9899 | cross-cutting business scenarios |
| T9900–T9999 | experimental |

List existing numbers first: `rg --files src/test/java -g 'T*_Tests.java'`.

## 2. Reuse the existing helpers

| Need | Helper / exemplar |
|---|---|
| MVC with security | extend `AbstractMVC` (`getMvcInstance()`, `CST_JWT_TOKEN` with all four roles); `@SpringBootTest(classes = Application.class)`; `@TestMethodOrder(OrderAnnotation)` — see `T8200_ProductController_UT_Tests` |
| JSON | `util/JsonMapper.writeToJson` / `readFromJson` |
| Kafka listeners in tests | `config/testsupport/KafkaTestListeners`; `KafkaSandbox` builders — see `T2100`, `T2600` |
| Processing without a broker | call the service directly — see `T1200_DBProcessor_UT_Tests` |
| Schema | `src/test/resources/schema.sql` (keep in sync with main) |
| Test configuration | `src/test/resources/application.yml` |

The test JWT is signed with the default secret of the test `application.yml` and carries the claim `rd.roles`. If either changes, the token in `AbstractMVC` must be regenerated.

## 3. Cases to cover

- success path;
- invalid input → 400 (when validation exists);
- **no `Authorization` header → 401** for secured endpoints;
- missing data → 404; unique-key conflict → 409;
- consumers: **same event delivered twice applies the effect once**; failure is not acknowledged; record reaches the DLT after retries;
- producers: serialization failure sends nothing; transaction abort is invisible to `read_committed` consumers;
- boundaries, empty inputs and concurrency when they affect correctness.

Test observable behavior, not private methods. Use JUnit + Mockito for isolated units; Spring context only when wiring is part of what is tested.

## 4. EDA-specific rules

- Unique topic names per test class when infrastructure is shared.
- Never use a Kafka offset as a business idempotency key.
- No `Thread.sleep` when a condition can be awaited (latch, polling with timeout).

## 5. Run

```text
./mvnw -Dtest=<ClassName> test
./mvnw test          # when the change is cross-cutting
```

Report exact commands and observed results. If a test needs unavailable infrastructure, explain the limitation instead of weakening the test or claiming success.
