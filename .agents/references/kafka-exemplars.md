# Kafka exemplars in this repository

Read the listed file before writing the equivalent piece. Paths are relative to `src/main/java/org/rd/fullstack/springbooteda/` unless they start with `src/`.

## Topic declaration

| What | Where | Notes |
|---|---|---|
| Topic names and group | `util/Constants.java` (`CST_TOPIC_KAFKA_REQ`, `CST_TOPIC_GROUP`) | Add new topic constants here. Naming: `APP-<Domain>-<Purpose>`. |
| DLT suffix, partitions, listener ids | `util/kafka/KafkaConstants.java` (`CST_TOPIC_DLT_POSTFIX = "-dlt"`, `CST_NBR_TOPICS_PARTITIONS`, `CST_LISTENER_*`) | One DLT per topic. |
| Topic + DLT registration | `config/KafkaConfig.java` → `KafkaSandbox.builder().addTopic(topic, topic + DLT, partitions, (short) 1)` | Replication factor 1 is sandbox-only; document the production value. |
| Embedded vs external broker | `application.yml` → `org.rd.fullstack.springbooteda.kafka.sandbox.*`; `util/kafka/EmbeddedBrokerLifecycle`, `ExternalBrokerLifecycle`; `doc/fr/guides_sandbox.md` | Default is embedded. |

## Consumer (at-least-once, manual ack, retry → DLT)

| What | Where |
|---|---|
| Listener container factory (`AckMode.MANUAL_IMMEDIATE`, error handler) | `config/KafkaConfig.java#kafkaListenerContainerFactory` |
| Error handler with bounded back-off and DLT recoverer | `KafkaSandbox#getErrorHandler(topic)`; bean `errorHandler()` in `config/KafkaConfig.java` |
| `@KafkaListener` exemplar | `srv/KafkaPipelineListener.java#listen` — skips and `nack`s during shutdown, delegates to a service, `ack.acknowledge()` **after** success, lets exceptions reach the error handler |
| Transactional, idempotent processing | `srv/ProcessorSrv.java#process` (`@Transactional`, skips requests whose result is no longer `PENDING`/`BACK_ORDER`, journal in `JrnEvent`) |
| Business idempotency key | `EventHeader.eventId` (an `util/token/EventToken`, generated in `PipelineSrv#publish`) tracked per consumer in `JrnEvent` (`consumerId` + `eventId`) by `ProcessorSrv#sanityCheck`; `replayId` marks replays. Never the offset. |
| Shutdown awareness | `srv/SmartLifecycleSrv.java` |
| Dynamic (programmatic) listeners | `KafkaSandbox#setupMessageListener(...)` / `removeMessageListener(...)` |
| Share groups (KIP-932) | `config/KafkaConfig.java#shareKafkaListenerContainerFactory`; `doc/fr/kafka_classique_share.md` |

A new consumer with its own topic needs its **own** `DefaultErrorHandler` (`kafkaSandbox.getErrorHandler(NEW_TOPIC)`) and its own container factory bean, otherwise failed records go to the DLT of `CST_TOPIC_KAFKA_REQ`.

## Producer

| What | Where |
|---|---|
| Transactional template | `KafkaSandbox#getKafkaTemplate(topic, true)` |
| Batch publication in one Kafka transaction | `srv/PipelineSrv.java#publish` (`template.executeInTransaction(...)`) — serializes **outside** the transaction |
| Keyed vs keyless partitioning | `srv/PipelineSrv.java#publish` (`useKey`: business key → same partition, ordering per key) |
| Event envelope | `dto/EventMessage`, `EventHeader`, `EventFooter`; JSON via `util/JsonMapper` |
| Database + Kafka consistency | Not atomic. Use the outbox pattern from `doc/fr/inbox_outbox_patterns.md` when both must succeed together. |

## Operations and observability

| What | Where |
|---|---|
| Pause/resume chain | `src/frontend/app/pages/operations/index.vue` → `services/PipelineService.ts` → `controller/PipelineController` → `srv/PipelineSrv#setPause` → `KafkaListenerPauseEvent` → `KafkaPipelineListener#onKafkaListenerPauseEvent` |
| Lag and consumer groups | `util/kafka/ConsumerGroupMonitor`, `LagAlertEvent`, `KafkaSandbox#getConsumerGroupMonitor` |
| Dashboard data | `KafkaSandbox#getDashboardData` → `controller/HealthController` `/api/kafkaDashboardData` → `pages/kafka/index.vue` |
| Offset seek (destructive) | `KafkaSandbox#seekConsumerGroupOffsets` — never expose through an endpoint without explicit request and confirmation |

## Tests to imitate

| Behavior | Test |
|---|---|
| Listener lifecycle, auto/manual start | `T2100_KafkaAuto_UT_Tests`, `T2200_KafkaManuel_UT_Tests` |
| End-to-end pipeline | `T2300_KafkaPipeline_UT_Tests` |
| Producer transactions | `T2500_KafkaTRX_UT_Tests` |
| Retry and DLT | `T2600_KafkaDLT_UT_Tests` (+ `config/testsupport/KafkaTestListeners`) |
| Replay | `T2800_KafkaReplay_UT_Tests` |
| Lag monitoring | `T3000_KafkaMonitoring_UT_Tests` |
| Idempotent processing without a broker | `T1200_DBProcessor_UT_Tests`, `T1210_DBProcessorMovement_UT_Tests` |
