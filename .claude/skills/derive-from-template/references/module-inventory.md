# Module inventory — what to delete and what to edit

Use this file **in the derived project**, after `scripts/derive.py` has run. Paths use the template package for readability; in the derived project replace `org/rd/fullstack/springbooteda` with the new package path.

Abbreviations: `J = src/main/java/<pkg>/`, `T = src/test/java/<pkg>/`, `F = src/frontend/app/`, `I = src/frontend/i18n/lang/{fr_CA,en_CA}.json`.

Rules:

- Delete whole files listed under **Delete**; perform the edits listed under **Edit** (coupling points). Do not leave dead code commented out.
- Remove modules in this order when several are dropped: **JasperReports → Flink → EDA core (Kafka + Hazelcast + journal/conciliation)**.
- After each module, compile (`./mvnw -q test-compile`) and fix every unresolved import before moving to the next one. The compiler is the source of truth for leftovers; this inventory is the plan.
- Remove the matching `doc/` and `doc/fr/` guides only if the user asks; otherwise keep them as reference.

---

## A. JasperReports (PDF report)

Independent. Safe to remove alone.

**Delete**

- `J/controller/ReportController.java`, `J/util/JasperUtils.java`, `J/dto/InventsReport.java`
- `src/main/resources/jasper/` (folder)
- `T/T1010_JasperUtils_UT_Tests.java`, `T/T8600_ReportController_UT_Tests.java`
- `F/components/vrd-pdfviewer.vue`, `F/services/PDFService.ts`, `F/services/PDFServiceCode.ts`, `F/services/PDFServiceException.ts`

**Edit**

- `pom.xml`: remove every `net.sf.jasperreports` dependency (`jasperreports`, `-functions`, `-fonts`, `-metadata`, `-javaflow`, `-data-adapters`, `-json`, `-pdf`) and the `jasperreports.version` property.
- `F/pages/inventories/index.vue`: remove the *report* button, `navigatePdf()`, `pdfDialog` and the `<vrd-pdfviewer>` dialog.
- `I`: remove `inventory.report.*` and `common.button.report` if no longer used.
- `doc/reports.md`, `doc/fr/rapports.md`: optional.

---

## B. Flink

Removable alone; the EDA pipeline keeps its direct Kafka path.

**Delete**

- `J/config/FlinkConfig.java`, `J/util/flink/` (folder), `J/srv/FlinkSrv.java`, `J/srv/FlinkPauseEvent.java`
- `J/util/TimeMapper.java` (only used by `FlinkSandbox`)
- `T/T2400_KafkaFlink_UT_Tests.java`, `T/T2450_FlinkPipeline_UT_Tests.java`
- `F/pages/flink/` (folder), `F/services/FlinkService.ts`, `F/types/FlinkDashboard.ts`, `F/types/FlinkSummary.ts`, `F/types/JobInfo.ts`
- `src/frontend/public/flink-logo.png`

**Edit**

- `pom.xml`: remove all `org.apache.flink` dependencies and the `flink.version`, `flink.kafka.version` properties.
- `src/main/resources/application.yml` and `src/test/resources/application.yml`: remove the `<prefix>.flink:` block (`sandbox` + `pipeline`) and the Flink `logging.level` entry.
- `src/main/resources/META-INF/additional-spring-configuration-metadata.json`: remove the `*.flink.*` entries.
- `J/util/Constants.java`: remove `CST_TOPIC_FLINK_REQ`.
- `J/config/KafkaConfig.java`: remove the second `.addTopic(Constants.CST_TOPIC_FLINK_REQ, ...)`.
- `J/srv/PipelineSrv.java`: remove the `FlinkPauseEvent` publication in `setPause`, make `publish` always target `CST_TOPIC_KAFKA_REQ`, remove the Flink DLT flush; update Javadoc mentioning `FlinkSrv`.
- `J/srv/KafkaPipelineListener.java`: update comments mentioning Flink.
- `J/dto/PipelineContext.java`: remove the `flink` field, constructor init, getter/setter.
- `F/types/PipelineContext.ts`: remove `flink`.
- `F/pages/operations/index.vue`: remove the `flink` option (definition, `byId(...)`, `apply("flink", ...)`, payload).
- `J/controller/HealthController.java`: remove the `FlinkSandbox` field/constructor parameter and the `/flinkDashboardData` endpoint.
- `F/layouts/default.vue`: remove the `flink` menu entry. `F/pages/index.vue`: remove the Flink logo.
- `I`: remove `layout.flink`, `flink.*`, `operations.flink*`.
- `Dockerfile.eda-middleware`, `deploy/eks/*.yaml`: remove Flink-specific settings if present.

---

## C. EDA core — Kafka pipeline + Hazelcast + journal/conciliation

These parts are coupled (`PipelineSrv` stores its context and stats in Hazelcast; the journal and conciliation read Kafka). Remove them **together** to obtain a plain Web/CRUD application. Remove Flink (B) first.

Keeping Kafka but dropping Hazelcast is **not** a deletion: it requires replacing the `IMap` storage in `PipelineSrv` (context, stats, locks) with another store. Treat it as a design change and ask the user.

**Delete — backend**

- `J/config/KafkaConfig.java`, `J/config/HazelcastConfig.java`, `J/config/TokenConfig.java`
- `J/util/kafka/` (folder), `J/util/hazelcast/` (folder), `J/util/token/` (folder)
- `J/srv/PipelineSrv.java`, `J/srv/ProcessorSrv.java`, `J/srv/KafkaPipelineListener.java`, `J/srv/KafkaListenerPauseEvent.java`, `J/srv/ConciliationSrv.java`
- `J/controller/PipelineController.java`, `J/controller/ConciliationController.java`, `J/controller/JrnEventController.java`
- `J/dto/PipelineContext.java`, `J/dto/StatsContext.java`, `J/dto/JrnEvent.java`, `J/dto/EventMessage.java`, `J/dto/EventHeader.java`, `J/dto/EventFooter.java`
- `J/dao/JrnEventRepository.java`
- `J/util/PipelineState.java`, `J/util/PipelineStateConverter.java`, `J/util/EventType.java`, `J/util/EventTypeConverter.java`, `J/util/JsonMapper.java` **only if** no remaining code uses it (CRUD tests do — keep it in that case)

**Delete — tests**

- `T/T1200_*`, `T/T1210_*`, `T/T1400_EventUtils_*`, `T/T1500_TokenToolskit_*`
- `T/T2000_*` … `T/T2900_*`, `T/T3000_*`, `T/T4000_*`, `T/T8700_*`, `T/T9000_*`
- `T/util/kafka/` (folder), `T/config/testsupport/KafkaTestListeners.java`
- `src/test/resources/batch-t2800-replay.trx`

**Delete — frontend**

- `F/pages/kafka/`, `F/pages/hazelcast/`, `F/pages/operations/`, `F/pages/jrn-events/` (folders)
- `F/services/KafkaService.ts`, `HazelcastService.ts`, `PipelineService.ts`, `JrnEventService.ts`, `ConciliationService.ts`
- `F/components/vrd-jrn-event-list.vue`, `F/components/vrd-finding-list.vue`
- `F/types/`: `KafkaDashboard`, `TopicSummary`, `GroupLagSummary`, `HazelcastDashboard`, `HazelcastMember`, `HazelcastPartitionInfo`, `HazelcastStats`, `PipelineContext`, `PipelineState`, `StatsContext`, `JrnEvent`, `EventType`, `Finding` (`.ts`)
- `src/frontend/public/kafka-logo.png`, `hazelcast-logo.png`

**Delete — packaging/docs (ask first)**

- `Dockerfile.eda-middleware`, `deploy/eks/autoscaling-keda.yaml` (lag-based autoscaling is meaningless without Kafka)

**Edit**

- `pom.xml`: remove `spring-kafka`, `spring-kafka-test`, `hazelcast-spring` and `hazelcast.version`.
- `application.yml` (main and test): remove `spring.kafka`, `<prefix>.kafka`, `<prefix>.hazelcast`.
- `additional-spring-configuration-metadata.json`: remove `*.kafka.*` (the file may become an empty array `[]`).
- `J/config/ApplicationConfig.java`: remove `@EnableKafka` and its import.
- `J/config/DatabaseConfig.java`: remove the *Fakes JrnEvents* block and the `JrnEventRepository`/`TokenToolskit` parameters.
- `J/controller/HealthController.java`: keep liveness/readiness endpoints, remove the sandbox fields and the `/kafkaDashboardData`, `/hazelcastDashboardData` endpoints.
- `J/util/Constants.java`: remove topic constants (delete the class if empty and unused).
- `J/srv/SmartLifecycleSrv.java`: generic graceful-shutdown bean; keep unless the user wants it removed.
- `J/srv/DataGeneratorSrv.java`, `J/dto/Request*`, `J/util/Operation*`, `J/util/Result*`: kept with the *requests* CRUD page; remove only if the user drops that page too (then also `T/T1100_*`, `T/T8400_*`, `F/pages/requests/`).
- `src/main/resources/schema.sql`, `src/test/resources/schema.sql`: drop `JRN_EVENT` table (and `REQUEST` if dropped).
- `F/layouts/default.vue`: remove the `infra` menu group and the `jrn-events` entry.
- `F/pages/index.vue`: remove Kafka/Hazelcast logos and related texts.
- `I`: remove `layout.{kafka,hazelcast,operations,infrastructure,jrn-events}`, `kafka.*`, `hazelcast.*`, `operations.*`, `jrn-event*`, `conciliation*`.
- `AGENTS.md` (derived): remove the *Kafka and EDA rules* section and the producer/consumer/listener skills from the table; delete `.agents/skills/create-springboot-producer`, `create-springboot-consumer`, `add-listener-control`, and `.agents/references/kafka-exemplars.md`.

---

## D. Demo data

**Edit** `J/config/DatabaseConfig.java`: remove the sample rows for entities the user did not ask to keep. Keep the class if other startup logic remains.

## E. Final residual check (in the derived project)

```text
rg -ni 'flink|hazelcast|jasper|kafka' src pom.xml   # only for removed modules
./mvnw test
cd src/frontend && npm install && npm run typecheck
```

Every hit for a removed module must be justified (e.g. a comment explaining the absence) or removed.
