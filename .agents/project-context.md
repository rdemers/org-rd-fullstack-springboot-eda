# Project context

## Purpose

This project is a Spring Boot and Nuxt sandbox for learning and demonstrating resilient event-driven systems, and the template from which new applications are derived (`derive-from-template` skill).

What the template **provides** to a derived application: a working project layout, JWT security with role-based authorization, CRUD vertical slices (backend + Nuxt), OpenAPI, Actuator health/metrics, structured logging, a Kafka at-least-once pipeline with retry/DLT, tests and Docker/EKS packaging.

What it **does not provide**: production-grade infrastructure. Kafka, Flink, Hazelcast and the database run embedded or in demonstration mode, the JWT secret has a demo default and users are in-memory. A derived application that targets production must replace these explicitly; call this out when a request crosses from demonstration into production architecture.

## Main paths

| Concern | Location |
|---|---|
| Java backend | `src/main/java/org/rd/fullstack/springbooteda/` |
| Spring configuration | `src/main/resources/application.yml` (+ `src/test/resources/application.yml`) |
| Database schema | `src/main/resources/schema.sql` **and** `src/test/resources/schema.sql` (keep both in sync) |
| Demo data | `config/DatabaseConfig.java` |
| Nuxt application | `src/frontend/app/` |
| Navigation menu | `src/frontend/app/layouts/default.vue` (`menuItems`) |
| Translations | `src/frontend/i18n/lang/fr_CA.json`, `en_CA.json` |
| Java tests | `src/test/java/org/rd/fullstack/springbooteda/` |
| Kafka utilities | `src/main/java/org/rd/fullstack/springbooteda/util/kafka/` |
| Frontend packaging | `build-web-app.xml` (called by `maven-antrun-plugin` at `prepare-package`) |
| French technical guides | `doc/fr/` |
| Deployment | `deploy/eks/`, `Dockerfile`, `Dockerfile.eda-middleware` |

## Modules

| Module | Optional? | Main entry points |
|---|---|---|
| Core (security, JWT, CRUD, OpenAPI, Actuator) | no | `SecurityConfig`, `JwtUtils`, `AbstractCrudController`, `Person/Product/Inventory/Request` |
| Kafka / EDA pipeline | yes (removed as one block) | `KafkaConfig`, `KafkaSandbox`, `PipelineSrv`, `ProcessorSrv`, `KafkaPipelineListener`, operations page |
| Hazelcast | only together with the pipeline (stores the pipeline context and stats) | `HazelcastConfig`, `HazelcastSandbox` |
| Flink | yes | `FlinkConfig`, `FlinkSandbox`, `FlinkSrv` |
| Journal & conciliation | yes (depends on Kafka) | `JrnEvent`, `ConciliationSrv`, jrn-events page |
| JasperReports | yes | `ReportController`, `JasperUtils`, `resources/jasper/` |

Exact files and coupling points: `.agents/skills/derive-from-template/references/module-inventory.md`.

## Test numbering

Test classes are named `T<NNNN>_<Subject>_<UT|IT|EXP>_Tests.java`. Choose the next free number in the band of the layer under test (leave gaps of 100 between subjects, 10–50 for variants of the same subject).

| Band | Layer | Examples |
|---|---|---|
| T1000–T1999 | Persistence, data generation, utilities, tokens, JWT | `T1000_DBJPA`, `T1300_JwtUtils` |
| T2000–T2999 | Kafka (stats, listeners, pipeline, transactions, DLT, replay, Flink integration) | `T2600_KafkaDLT` |
| T3000–T3999 | Kafka monitoring / consumer groups | `T3000_KafkaMonitoring` |
| T4000–T4999 | Hazelcast | `T4000_Hazelcast` |
| T8000–T8999 | Web controllers (MVC, extend `AbstractMVC`) | `T8200_ProductController` |
| T9000–T9899 | Cross-cutting business scenarios (conciliation…) | `T9000_Concilliation` |
| T9900–T9999 | Experimental (`_EXP_Tests`, not run by default) | `T9999_HaveFun` |

## Existing operational pattern

The operations page controls pipeline state through `PipelineService` and `PipelineController`. `PipelineSrv` publishes an event and `KafkaPipelineListener` applies pause/resume through `KafkaListenerEndpointRegistry`. `KafkaSandbox` also supports dynamically managed listener containers and consumer-group monitoring.

## Important references

- `doc/fr/architecture_et_conception_des_topics.md`
- `doc/fr/reconnaissance_et_idempotence_consommateur.md`
- `doc/fr/semantiques_livraison_et_fiabilite.md`
- `doc/fr/patrons_persistance_et_transaction.md`
- `doc/fr/inbox_outbox_patterns.md`
- `doc/fr/gouvernance_et_observabilite.md`
- `doc/fr/guides_docker.md`
- `.agents/references/kafka-exemplars.md`
- `.agents/skills/create-springboot-web/references/crud-vertical-slice.md`
