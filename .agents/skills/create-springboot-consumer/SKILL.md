---
name: create-springboot-consumer
description: Add a Kafka consumer (@KafkaListener) with at-least-once delivery, manual acknowledgement after durable processing, business idempotency, retry and dead-letter topic, plus tests. Use for requests such as "consume a topic", "listen for events" or "add a listener". Not for publishing events (create-springboot-producer) or for pause/resume UI (add-listener-control).
---

# Create a Kafka consumer

Read `.agents/references/kafka-exemplars.md` first, then the closest exemplar files it lists (`KafkaPipelineListener`, `ProcessorSrv`, `config/KafkaConfig`).

## 1. Contract — clarify or assume

| Item | Default |
|---|---|
| Topic | new constant in `util/Constants.java`, name `APP-<Domain>-<Purpose>`, DLT `<topic>-dlt` |
| Envelope | `EventMessage<EventHeader, Payload, EventFooter>` as JSON string (`util/JsonMapper`) |
| Key / value serialization | `String` / `String` (JSON) |
| Consumer group | new constant, one per consuming capability (do not reuse `CST_TOPIC_GROUP` for a different capability) |
| Concurrency | `kafka.sandbox.concurrency` |
| Side effects | database writes in one `@Transactional` service method |
| Idempotency key | `EventHeader.eventId` (+ consumer id), checked before the side effect — never the offset |
| Ack / retry / DLT | `AckMode.MANUAL_IMMEDIATE`, ack after success, bounded retry, then DLT |
| Broker | embedded sandbox |
| Control page | no (use `add-listener-control` if requested) |

Ask only for the topic's business meaning and payload fields when they are not given.

## 2. Implement (vertical slice)

1. **Topic**: constants + `.addTopic(topic, topic + DLT, partitions, (short) 1)` in `config/KafkaConfig.java`.
2. **Error handling**: a container factory bean for this topic whose `CommonErrorHandler` is `kafkaSandbox.getErrorHandler(<topic>)`. Reusing `kafkaListenerContainerFactory` would send failures to the DLT of `CST_TOPIC_KAFKA_REQ`.
3. **Payload model** in `dto/` (record when immutable).
4. **Service** `srv/XxxSrv` with a `@Transactional` method that: checks idempotency (journal row or business state), applies the side effect, records the event as processed — all in the same transaction.
5. **Listener** `srv/XxxListener` imitating `KafkaPipelineListener#listen`: unique `id` (constant in `KafkaConstants`), skip + `nack` when `SmartLifecycleSrv` is not running, delegate to the service, `ack.acknowledge()` after it returns, let exceptions propagate to the error handler.
6. **Status/control API and UI** only if requested.
7. **Documentation**: add a row for the topic (name, key, schema, producer, consumer group, partitions, replay behavior) in the derived app's documentation or `doc/` page chosen with the user.

## 3. Tests (see `write-springboot-tests`)

- service: first delivery applies the effect; **same event twice applies it once**; failure rolls back (no partial state);
- listener: not acknowledged when the service throws; record reaches `<topic>-dlt` after retries (imitate `T2600_KafkaDLT_UT_Tests`);
- use unique topic names per test class.

## 4. Verify

```text
./mvnw -Dtest='T2*_<Subject>*_UT_Tests' test
./mvnw test
```

## References

- `doc/fr/reconnaissance_et_idempotence_consommateur.md`
- `doc/fr/semantiques_livraison_et_fiabilite.md`
- `doc/fr/patrons_persistance_et_transaction.md`
- `doc/fr/architecture_et_conception_des_topics.md`
