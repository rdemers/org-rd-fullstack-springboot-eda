---
name: create-springboot-producer
description: Add a Kafka producer or publication flow (endpoint, scheduled or event-triggered publisher) with topic declaration, keying strategy, event envelope, transactional or outbox publication and tests. Use for requests such as "publish an event", "send to Kafka" or "add a producer". Not for consuming (create-springboot-consumer).
---

# Create a Kafka producer

Read `.agents/references/kafka-exemplars.md` first, then `srv/PipelineSrv#publish` (transactional batch publication) and `config/KafkaConfig.java`.

## 1. Contract — clarify or assume

| Item | Default |
|---|---|
| Topic | new constant in `util/Constants.java` (`APP-<Domain>-<Purpose>`) + DLT, registered in `config/KafkaConfig.java` |
| Owner | the capability that publishes (state it) |
| Key | stable business key when per-entity ordering matters (e.g. product code); `null` + round-robin otherwise |
| Envelope | `EventMessage<EventHeader, Payload, EventFooter>`; `eventId` = new `EventToken`, `version`, `batchId`, `replayId` |
| Serialization | JSON string via `util/JsonMapper`; schema evolution = additive fields only |
| Template | `kafkaSandbox.getKafkaTemplate(topic, true)` (transactional) |
| Trigger | secured REST endpoint (`ROLE_INSERT`) unless stated otherwise |
| Broker | embedded sandbox |

## 2. Consistency decision (state it explicitly)

| Need | Approach |
|---|---|
| Only publish (no DB write) | Kafka transaction (`executeInTransaction`) for multi-record atomicity |
| DB write **and** publish must both happen | Transactional **outbox**: write the event row in the business transaction, publish from the outbox (`doc/fr/inbox_outbox_patterns.md`). Never claim DB + Kafka atomicity without it. |
| Best effort notification | plain send + logged failure, documented as such |

## 3. Implement (vertical slice)

1. Topic constants and registration.
2. Payload record in `dto/`.
3. Publisher service in `srv/`: serialize **outside** the Kafka transaction (as `PipelineSrv#publish`), then send inside `executeInTransaction`; propagate correlation/replay metadata.
4. Trigger: controller endpoint (thin, `@PreAuthorize`, OpenAPI) or `@Scheduled`/event listener.
5. Metrics/logs: count published and failed records; log topic, key and `eventId`, never full payloads with personal data.
6. Documentation row: topic, key, schema, producer identity, retry behavior.

## 4. Tests (see `write-springboot-tests`)

- successful publication observed by a test consumer (imitate `T2500_KafkaTRX_UT_Tests`);
- serialization failure does not send anything;
- transaction abort leaves no committed record for `read_committed` consumers;
- keyed messages for the same key land on the same partition (when keying is required).

## 5. Verify

```text
./mvnw -Dtest='T2*_<Subject>*_UT_Tests' test
./mvnw test
```

Add `npm run typecheck` when a UI trigger is added.

## References

- `doc/fr/architecture_et_conception_des_topics.md`
- `doc/fr/patrons_persistance_et_transaction.md`
- `doc/fr/inbox_outbox_patterns.md`
- `doc/fr/semantiques_livraison_et_fiabilite.md`
- `doc/fr/gouvernance_et_observabilite.md`
