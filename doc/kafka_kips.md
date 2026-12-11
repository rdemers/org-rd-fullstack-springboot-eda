# Kafka KIPs used by this project

> Part of the **Kafka Engineering Guide** of `org-rd-fullstack-springboot-eda`. See the [project README](../README.md). Version française : [KIP Kafka utilisés par ce projet](./fr/kip_kafka.md).

**Scope:** the Kafka Improvement Proposals (KIPs) that this project actually relies on, and the ones that directly affect the EDA patterns described in this guide. For each KIP: what it changes, the Kafka version in which it became usable, where it shows up in the code, and what to watch for. The guide ends with the gaps and recommendations found while reviewing the code against these KIPs.

## Table of contents

- [What a KIP is, and which Kafka version this project uses](#what-a-kip-is-and-which-kafka-version-this-project-uses)
- [Summary table](#summary-table)
- [Platform foundations](#platform-foundations)
- [Producer, transactions and partitioning](#producer-transactions-and-partitioning)
- [Consumer groups and rebalancing](#consumer-groups-and-rebalancing)
- [Share groups (queues for Kafka)](#share-groups-queues-for-kafka)
- [Admin APIs used by the sandbox](#admin-apis-used-by-the-sandbox)
- [Observability](#observability)
- [Kafka Streams KIPs (relevant, not used)](#kafka-streams-kips-relevant-not-used)
- [How this project applies it](#how-this-project-applies-it)
- [Gaps and recommendations](#gaps-and-recommendations)
- [Sources & further reading](#sources--further-reading)

## What a KIP is, and which Kafka version this project uses

A **KIP** (*Kafka Improvement Proposal*) is the design document through which any significant change to Apache Kafka — a new protocol, a public API, a configuration, a default — is discussed, voted and tracked. A KIP number is therefore the most precise way to name a Kafka behaviour: "KIP-848" says more than "the new consumer". A KIP being *accepted* does not mean it is usable: always check the release in which it was delivered and its maturity (early access, preview, GA/production-ready).

Versions involved in this project:

| Component | Kafka version | Origin |
| --- | --- | --- |
| Kafka clients (producer, consumer, share consumer, admin) | **4.4** | Spring Boot 4.2.0 BOM → Spring for Apache Kafka 4.2 → `kafka-clients` 4.4.0 |
| Embedded broker (`EmbeddedKafkaKraftBroker`) | **4.4** | `spring-kafka-test`, same Kafka version as the clients |
| Broker of the `eda-middleware` Docker image | **4.3.1** | `KAFKA_VERSION` in [`Dockerfile.eda-middleware`](../Dockerfile.eda-middleware) |
| Flink Kafka source | resolved by Maven (BOM) | `flink-connector-kafka` 5.0.0-2.2 |

> Confirm the resolved versions with `mvn dependency:tree -Dincludes=org.apache.kafka`. A KIP that needs broker support (KIP-848, KIP-932, KIP-1191, …) is only available if **both** the client and the broker are recent enough.

## Summary table

Status in this project: **Used** = active in the code; **Implicit** = the project depends on it without configuring it; **Relevant** = not used, but it changes a pattern discussed in the guide.

| KIP | Subject | Kafka | Status | Where |
| --- | --- | --- | --- | --- |
| [KIP-500](#kip-500--kraft-kafka-without-zookeeper) / KIP-833 | KRaft, ZooKeeper removed | 3.3 GA, 4.0 KRaft-only | Implicit | `EmbeddedKafkaKraftBroker`, middleware image |
| [KIP-896](#kip-896--removal-of-old-protocol-versions) | Old client protocol versions removed | 4.0 | Implicit | Client/broker compatibility |
| [KIP-1043](#kip-1043--administration-of-groups) | `Admin.listGroups()`, `GroupType`, `GroupState` | 4.0 | Used | `KafkaSandbox.calculateConsumerGroupsLag`, `ConsumerGroupMonitor` |
| [KIP-98](#kip-98--idempotent-producer-and-transactions) | Idempotent producer, transactions, `read_committed` | 0.11 | Used | `PipelineSrv.publish`, `ConfigProvider` |
| [KIP-679](#kip-679--strongest-producer-delivery-guarantee-by-default) | `acks=all` + idempotence by default | 3.0 | Implicit | `ConfigProvider.buildProducerConfig` |
| [KIP-447](#kip-447--producer-scalability-for-exactly-once-semantics) | EOS fencing by consumer group metadata | 2.5 | Relevant | Not used (no consume-transform-produce) |
| [KIP-890](#kip-890--transactions-server-side-defense) | Transactions server-side defense (TV2) | 4.0 | Implicit | Transactional publish |
| [KIP-480](#kip-480-and-kip-794--sticky-partitioner) / KIP-794 | Sticky partitioner for keyless records | 2.4 / 3.3 | Worked around | Explicit round-robin partition in `PipelineSrv.publish` |
| [KIP-62](#kip-62-kip-345-kip-429-kip-735--classic-protocol-building-blocks) | `max.poll.interval.ms`, background heartbeat | 0.10.1 | Implicit | `max.poll.records=10` sizing |
| [KIP-345](#kip-62-kip-345-kip-429-kip-735--classic-protocol-building-blocks) | Static membership (`group.instance.id`) | 2.3 | Relevant | Recommended for EKS |
| [KIP-429](#kip-62-kip-345-kip-429-kip-735--classic-protocol-building-blocks) | Incremental cooperative rebalancing | 2.4 | Relevant | Classic protocol only |
| [KIP-735](#kip-62-kip-345-kip-429-kip-735--classic-protocol-building-blocks) | `session.timeout.ms` default 45 s | 3.0 | Relevant | Classic protocol only |
| [KIP-848](#kip-848--next-generation-consumer-rebalance-protocol) | Next-generation consumer rebalance protocol | 4.0 GA | **Used** | `group.protocol=consumer` in `ConfigProvider` |
| [KIP-1237 / KIP-1274](#kip-1237-and-kip-1274--towards-the-end-of-the-classic-protocol) | Classic protocol on its way out | 4.3 | Relevant | Embedded broker properties |
| [KIP-932](#kip-932--queues-for-kafka-share-groups) | Share groups (queues for Kafka) | 4.0 EA, 4.1 preview, **4.2 production-ready** | **Used** | Share factories, share listeners, tests T2100/T2200 |
| [KIP-1206](#kip-1206--strict-max-records-for-share-consumers) | `share.acquire.mode=record_limit` | 4.2 | **Used** | `ConfigProvider.buildShareConsumerConfig` |
| [KIP-1222](#kip-1222--acquisition-lock-renewal-renew) | `RENEW` acknowledgement | 4.2 | Used (tests) | `ack.renew()` in `T2200_KafkaManuel_UT_Tests` |
| [KIP-1191](#kip-1191--dead-letter-queues-for-share-groups) | Broker-side DLQ for share groups | 4.4 | Relevant | Custom DLT recoverer used instead |
| [KIP-1240 / KIP-1323](#kip-1240-and-kip-1323--share-group-administration) | Share group configs / offsets initialization | 4.3 / 4.4 | Relevant | `configureShareGroupOffsetReset` |
| [KIP-107](#kip-107-kip-339-kip-396-kip-709--admin-apis) | `Admin.deleteRecords` | 0.11 | Used | `KafkaSandbox.flushTopic` |
| [KIP-339](#kip-107-kip-339-kip-396-kip-709--admin-apis) | `Admin.incrementalAlterConfigs` | 2.3 | Used | `configureShareGroupOffsetReset` |
| [KIP-396](#kip-107-kip-339-kip-396-kip-709--admin-apis) | `alterConsumerGroupOffsets`, `listOffsets` | 2.5 | Used | `seekConsumerGroupOffsets`, lag |
| [KIP-709](#kip-107-kip-339-kip-396-kip-709--admin-apis) | Batched `listConsumerGroupOffsets` | 3.3 | Used | Lag computation |
| [KIP-714](#kip-714--client-metrics-and-observability) | Client metrics pushed to the broker | 3.7 | Relevant | Observability |
| [KIP-1071 / KIP-1034](#kafka-streams-kips-relevant-not-used) | Streams rebalance protocol / Streams DLQ | 4.2 | Relevant | Kafka Streams not used |

## Platform foundations

### KIP-500 — KRaft (Kafka without ZooKeeper)

**What it changes.** KIP-500 replaces ZooKeeper with a Raft-based metadata quorum (KRaft) run by Kafka controllers; cluster metadata lives in the internal `__cluster_metadata` topic. KRaft was declared production-ready in Kafka 3.3 (KIP-833), and **Kafka 4.0 removed ZooKeeper mode entirely**.

**In this project.** The embedded broker is a Spring Kafka `EmbeddedKafkaKraftBroker` (see [`EmbeddedBrokerLifecycle`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/EmbeddedBrokerLifecycle.java)) and the middleware image runs a single node with `process.roles=broker,controller`. `__cluster_metadata` is one of the reserved names rejected by [`TopicConfig`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/TopicConfig.java). A KRaft-specific detail shows up in [`BrokerLifecycle.syncTopic`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/BrokerLifecycle.java): `createTopics()` completes when the *controller* has committed the topic, but broker metadata is updated asynchronously, so the sandbox polls `listTopics()` until the new topics are visible.

### KIP-896 — Removal of old protocol versions

Kafka 4.0 removed the client protocol API versions older than Kafka 2.1. Clients 4.x cannot talk to brokers older than 2.1 and vice versa. Irrelevant for the embedded broker, but worth checking before pointing the sandbox at an existing corporate cluster.

### KIP-1043 — Administration of groups

KIP-1043 makes `Admin.listGroups()` the single way to list **all** groups (classic, consumer, share, streams), each with a `GroupType`, and replaces `ConsumerGroupState` with a unified `GroupState` (`groupState()` methods). The sandbox uses exactly this API: `calculateConsumerGroupsLag(...)` lists every group and keeps `GroupType.CONSUMER` and `GroupType.CLASSIC`, and both the dashboard and [`ConsumerGroupMonitor`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/ConsumerGroupMonitor.java) read `ConsumerGroupDescription.groupState()`. Share groups are listed but deliberately filtered out of the lag computation (their progress is not a committed offset; see [KIP-932](#kip-932--queues-for-kafka-share-groups)).

## Producer, transactions and partitioning

### KIP-98 — Idempotent producer and transactions

**What it changes.** KIP-98 (Kafka 0.11) introduced the idempotent producer (producer id + per-partition sequence numbers, so retries do not duplicate) and transactions (`transactional.id`, `initTransactions` / `beginTransaction` / `commitTransaction`, transaction markers, and the `read_committed` isolation level for consumers).

**In this project.** [`PipelineSrv.publish()`](../src/main/java/org/rd/fullstack/springbooteda/srv/PipelineSrv.java) sends a whole batch inside one `KafkaTemplate.executeInTransaction(...)`; [`ConfigProvider.buildTransactionalProducerConfig`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/ConfigProvider.java) sets `transactional.id` and `enable.idempotence=true`; every consumer (and the Flink `KafkaSource`) reads with `isolation.level=read_committed`. See [Reliability & Delivery Semantics](./reliability_and_delivery_semantics.md#kafka-transactions-and-read-process-write).

**Watch for.** The sandbox uses a **random** `transactional.id` (`ks-trx-<UUID>`) per template/producer. That gives atomic writes, but no fencing of a "zombie" producer across restarts, which requires a *stable* id per logical producer.

### KIP-679 — Strongest producer delivery guarantee by default

Since Kafka 3.0, producers default to `acks=all` and `enable.idempotence=true` (idempotence is silently disabled if a conflicting setting is given, e.g. `acks=1` or `max.in.flight.requests.per.connection > 5`). [`ConfigProvider.buildProducerConfig`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/ConfigProvider.java) sets `acks=all` and `retries=5`, which are compatible, so the **non-transactional producers of the sandbox (including the DLT templates) are idempotent through this default** even though the code does not set `enable.idempotence`.

### KIP-447 — Producer scalability for exactly-once semantics

KIP-447 (Kafka 2.5) lets a transactional producer be fenced by **consumer group metadata** (`sendOffsetsToTransaction(offsets, consumer.groupMetadata())`) instead of requiring one `transactional.id` per input partition. It is the basis of Kafka Streams `exactly_once_v2` and of Spring Kafka's container-managed transactions. **Not used here:** the pipeline is not a Kafka-to-Kafka consume-transform-produce flow; the consumer writes to a database and acknowledges manually (at-least-once + idempotency). It becomes relevant if a step ever republishes to Kafka from a listener.

### KIP-890 — Transactions server-side defense

KIP-890 hardens transactions against hanging transactions and records written to the wrong transaction. Its second phase ("Transactions V2", Kafka 4.0, controlled by the `transaction.version` feature) bumps the producer epoch at every transaction and removes the separate `AddPartitionsToTxn` round trip. Clients 4.x use it automatically when the broker has it enabled, so the transactional publish of `PipelineSrv` benefits from it without any code change. A hanging transaction is especially harmful here because it blocks every `read_committed` consumer (the listener and the Flink source) at the last stable offset.

### KIP-480 and KIP-794 — Sticky partitioner

Since Kafka 2.4 (KIP-480), records **without a key** are not spread record by record: the default partitioner sticks to one partition until the batch is full or sent, then moves on; KIP-794 (Kafka 3.3) made the spread more uniform and load-aware. The consequence for this project is direct: the whole keyless batch of `PipelineSrv.publish()` is sent inside **one transaction**, so the sticky partitioner would put almost every record on a single partition, consumed by a single thread — hiding the very concurrency anomaly the sandbox wants to show. The code therefore computes the partition itself (`partitionIndex++ % partitionCount`) when the `key` option is off. See [Architecture & Topic Design](./architecture_and_topic_design.md#how-this-project-applies-it).

## Consumer groups and rebalancing

### KIP-62, KIP-345, KIP-429, KIP-735 — classic protocol building blocks

These KIPs shaped the **classic** group protocol that most literature describes:

- **KIP-62** (0.10.1) moved heartbeats to a background thread and introduced `max.poll.interval.ms`: a processing thread that stops calling `poll()` is evicted even if heartbeats continue. This still applies with KIP-848 and is why the project bounds `max.poll.records` to 10.
- **KIP-345** (2.3) added **static membership** (`group.instance.id`): a member that restarts with the same id within the session timeout gets its partitions back without a rebalance. Still supported by KIP-848; recommended for EKS pods (e.g. StatefulSet ordinal).
- **KIP-429** (2.4) added **incremental cooperative rebalancing** (`CooperativeStickyAssignor`): only the partitions that move are revoked. Classic protocol only.
- **KIP-735** (3.0) raised the default `session.timeout.ms` from 10 s to 45 s. Classic protocol only (with KIP-848 the session timeout is a broker/group setting).

### KIP-848 — Next-generation consumer rebalance protocol

**What it changes.** KIP-848 moves group coordination to the broker:

- members send their subscription in a `ConsumerGroupHeartbeat`; the **group coordinator computes the target assignment** with a server-side assignor (`uniform` by default, or `range`; `group.consumer.assignors` on the broker, `group.remote.assignor` on the client);
- each member is **reconciled independently** and incrementally: a partition is revoked from its owner before being assigned to another, and unaffected members keep consuming — no global synchronization barrier, no "stop-the-world";
- session timeout and heartbeat interval become **broker/group configurations** (`group.consumer.session.timeout.ms`, `group.consumer.heartbeat.interval.ms`);
- the client settings `partition.assignment.strategy`, `session.timeout.ms`, `heartbeat.interval.ms` and `KafkaConsumer.enforceRebalance()` are **not usable**: they fail with a `ConfigException` when `group.protocol=consumer`;
- `max.poll.interval.ms` and static membership (`group.instance.id`) remain.

KIP-848 has been **GA since Kafka 4.0** (early access in 3.7). The broker enables it by default; on the client it is **opt-in** with `group.protocol=consumer` (the client default is still `classic` in Kafka 4.x).

**In this project.** [`ConfigProvider.buildConsumerConfig`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/ConfigProvider.java) sets it for every classic consumer the sandbox builds — the `consumerFactory` behind the `@KafkaListener`, the programmatic listeners, and the throw-away consumers:

```java
// Activation of the KIP-848 rebalancing protocol (replaces "classic")
props.put(ConsumerConfig.GROUP_PROTOCOL_CONFIG, "consumer");
```

None of the forbidden classic settings is set by the sandbox. Two consumers are **outside** KIP-848: the Flink `KafkaSource`, which assigns partitions itself and never joins the group, and the conciliation's DLT reader, which uses `assign()` without a group id. Spring for Apache Kafka supports KIP-848 since 4.0.

**Watch for.** Do not add classic-only properties through a topic's `extraConsumerProps` (they would make the consumer fail at creation). Lag tools work unchanged (committed offsets are still stored in `__consumer_offsets`). See [Lifecycle & Operations](./lifecycle_and_operations.md#the-kip-848-consumer-protocol-used-by-this-project).

### KIP-1237 and KIP-1274 — towards the end of the classic protocol

- **KIP-1237** (Kafka 4.3) deprecates the broker setting `group.coordinator.rebalance.protocols`, now that the broker always enables the classic, consumer and share protocols. The embedded broker's properties in `EmbeddedBrokerLifecycle` keep that entry commented out as *Obsolete* — consistent with this KIP.
- **KIP-1274** (first phase in Kafka 4.3) starts the deprecation path of the classic protocol in `KafkaConsumer`: consumers that still use it log a message recommending `group.protocol=consumer`, and the classic client configurations are slated for deprecation. Projects that, like this one, already use KIP-848 are unaffected.

## Share groups (queues for Kafka)

### KIP-932 — Queues for Kafka (share groups)

**What it changes.** A **share group** lets several consumers read the *same* partitions cooperatively. The broker hands out records (not partitions), each with an **acquisition lock** (`group.share.record.lock.duration.ms`, 30 s by default) and a **delivery count** (`group.share.delivery.count.limit`, 5 by default). The consumer acknowledges each record:

| Acknowledgement | Effect |
| --- | --- |
| `ACCEPT` | Processed; never redelivered. |
| `RELEASE` | Give it back; redelivered (delivery count incremented). |
| `REJECT` | Unprocessable; archived, never redelivered. |
| `RENEW` | Extend the acquisition lock (KIP-1222, see below). |

When the delivery count limit is reached, the record is archived. Progress is kept by the share coordinator in the internal topic `__share_group_state` (not as committed offsets). Ordering is not guaranteed and delivery is **at-least-once**. Where a share group starts reading is a **group configuration**, `share.auto.offset.reset` (`latest` by default), set through the Admin API — not a consumer property.

Maturity: early access in Kafka 4.0, preview in 4.1, **production-ready in Kafka 4.2**. On clusters with fewer than 3 brokers, `share.coordinator.state.topic.replication.factor` and `share.coordinator.state.topic.min.isr` must be set to 1 before using share groups.

**In this project.** The conceptual comparison is in [Classic Approach vs Share Groups](./kafka_classic_share.md). In the code:

- [`ConfigProvider.buildShareConsumerConfig`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/ConfigProvider.java) sets `share.acknowledgement.mode=explicit` (each record must be acknowledged) and `share.acquire.mode=record_limit` (KIP-1206);
- [`config/KafkaConfig`](../src/main/java/org/rd/fullstack/springbooteda/config/KafkaConfig.java) declares a `shareConsumerFactory` and a `shareKafkaListenerContainerFactory` (`ShareAckMode.MANUAL`), so any `@KafkaListener(containerFactory = "shareKafkaListenerContainerFactory")` receives a `ShareAcknowledgment`;
- [`KafkaSandbox`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/KafkaSandbox.java) offers `setupShareMessageListener(...)` (programmatic share containers), `configureShareGroupOffsetReset(groupId)` (sets `share.auto.offset.reset=earliest` with `incrementalAlterConfigs`), and a `ShareConsumerRecordRecoverer`: on a listener exception the record is copied to the DLT of its source topic and `REJECT`-ed, or `RELEASE`-d if the DLT publication fails;
- the embedded broker sets the share coordinator replication factor and min ISR to 1;
- the share consumers are exercised by `T2100_KafkaAuto_UT_Tests` (annotation-driven) and `T2200_KafkaManuel_UT_Tests` (programmatic, with `ACCEPT`/`RELEASE`/`REJECT`/`RENEW` cases). **The business pipeline itself uses a classic consumer group** (`APP-Topic-Group`), because per-product ordering matters when the `key` option is on.

```java
// Annotation-driven share consumer (see KafkaTestListeners in the tests).
@KafkaListener(topics = "...", groupId = "...", containerFactory = "shareKafkaListenerContainerFactory")
public void listen(ConsumerRecord<String, String> record, ShareAcknowledgment ack) {
    process(record.value());
    ack.acknowledge();            // ACCEPT (ack.release() / ack.reject() otherwise)
}
```

### KIP-1206 — Strict max records for share consumers

Before Kafka 4.2 a share fetch could return more records than `max.poll.records`, because records are acquired by batch. KIP-1206 adds the consumer setting `share.acquire.mode`: `batch_optimized` (default) or **`record_limit`**, which makes `max.poll.records` a hard limit. The project uses `record_limit` with `max.poll.records=10`, which bounds the work held under acquisition locks by one consumer.

### KIP-1222 — Acquisition lock renewal (`RENEW`)

Kafka 4.2 adds the `RENEW` acknowledgement type (explicit mode only): a consumer whose processing may exceed the acquisition lock duration can extend the lock without changing the record's state, instead of losing the record to another consumer and processing it twice. Spring for Apache Kafka 4.1 exposes it as `ShareAcknowledgment.renew()`. `RENEW` is not a final acknowledgement: the record must still be accepted, released or rejected afterwards. **Exercised in `T2200_KafkaManuel_UT_Tests`** (a `RENEW:` message is renewed only, so it is redelivered later); not used by the business pipeline, which runs on a classic consumer group.

### KIP-1191 — Dead-letter queues for share groups

Kafka 4.4 adds broker-side DLQs for share groups (requires the `share.version` feature at level 2). Records that reach the delivery count limit, or that are rejected, are written by the broker to the topic named by the **group configuration** `errors.deadletterqueue.topic.name`. Broker-side guard rails: the topic name must start with `errors.deadletterqueue.topic.name.prefix` (default `dlq.`), the topic must have `errors.deadletterqueue.group.enable=true`, automatic creation is controlled by `errors.deadletterqueue.auto.create.topics.enable`, and copying the original record data is opt-in (`errors.deadletterqueue.copy.record.enable`). DLQ records carry `__dlq.errors.*` context headers.

**In this project** the share DLT is handled **client-side** by the `ShareConsumerRecordRecoverer` (copy + `REJECT`), which works on any Kafka ≥ 4.2 broker but only for listener exceptions — not for records archived after too many `RELEASE`s or lock timeouts. Moving to KIP-1191 would also cover those, at the price of a naming convention (`dlq.` prefix by default) that differs from the project's `-dlt` suffix.

### KIP-1240 and KIP-1323 — Share group administration

KIP-1240 (Kafka 4.3) adds new broker and group configurations to control share group behaviour, and KIP-1323 (Kafka 4.4) lets `kafka-share-groups.sh` initialize share group offsets from a file (for example from a consumer group's committed offsets, to migrate a consumer group to a share group). The sandbox's `configureShareGroupOffsetReset(...)` sleeps 2 s after the config change because the embedded broker acknowledges it before the share coordinator applies it; re-test that workaround when upgrading.

## Admin APIs used by the sandbox

### KIP-107, KIP-339, KIP-396, KIP-709 — admin APIs

| KIP | API | Kafka | Used by |
| --- | --- | --- | --- |
| KIP-107 | `Admin.deleteRecords(...)` | 0.11 | `KafkaSandbox.flushTopic` / `flushDLTForTopic` — purges the DLTs before a non-replay run |
| KIP-339 | `Admin.incrementalAlterConfigs(...)` | 2.3 | `KafkaSandbox.configureShareGroupOffsetReset` (resource type `GROUP`) |
| KIP-396 | `Admin.alterConsumerGroupOffsets(...)`, `Admin.listOffsets(...)` | 2.5 | `KafkaSandbox.seekConsumerGroupOffsets`, log-end offsets for the lag |
| KIP-709 | `Admin.listConsumerGroupOffsets(Map<String, ListConsumerGroupOffsetsSpec>)` (several groups in one request) | 3.3 | `calculateConsumerGroupsLag`, `ConsumerGroupMonitor.checkGroups` |

`alterConsumerGroupOffsets` is refused by the broker while the group has active members: that is a property of the API, not a sandbox limitation.

## Observability

### KIP-714 — Client metrics and observability

KIP-714 (Kafka 3.7) lets the broker request metrics from clients (producer, consumer, admin) through the `GetTelemetrySubscriptions` / `PushTelemetry` APIs; operators choose which metrics and which clients with `kafka-client-metrics.sh`, and a broker-side `ClientTelemetry` plugin exports them. It gives a cluster-side view of client health without instrumenting each application. Clients 3.7+ support it (`enable.metrics.push`, default `true`); the broker needs a metrics reporter that implements the telemetry plugin. **Not configured in this project**, which exposes Kafka health through its own dashboard; see [Governance & Observability](./governance_and_observability.md#kafka-metrics).

## Kafka Streams KIPs (relevant, not used)

The project does not use Kafka Streams, but two recent KIPs change the comparison made in [Reliability & Delivery Semantics](./reliability_and_delivery_semantics.md#kafka-streams-exactly-once-semantics):

- **KIP-1071** — the Streams rebalance protocol, built on KIP-848 (broker-side task assignment; early access in 4.1, GA in 4.2).
- **KIP-1034** — native dead-letter queues for Kafka Streams exception handlers (Kafka 4.2); Spring for Apache Kafka 4.1 provides matching handlers.

## How this project applies it

```mermaid
flowchart LR
    subgraph Producer
        P["PipelineSrv.publish()<br/>transactional (KIP-98, KIP-890)<br/>acks=all, idempotent (KIP-679)<br/>explicit partition (KIP-480/794)"]
    end
    P --> T[("APP-Kafka-Requests / APP-Flink-requests<br/>KRaft broker (KIP-500)")]
    T -->|"read_committed<br/>group.protocol=consumer (KIP-848)"| L["@KafkaListener<br/>APP-Topic-Group"]
    T -->|"Flink KafkaSource<br/>(no group membership)"| F["Flink job"]
    T -.->|"share consumers (KIP-932, KIP-1206)<br/>tests T2100/T2200"| S["Share listeners"]
    A["KafkaSandbox admin<br/>KIP-107, 339, 396, 709, 1043"] -.-> T
```

| Concern | Setting / API | KIP | Code |
| --- | --- | --- | --- |
| Atomic batch publish | `executeInTransaction`, `transactional.id` | 98, 890 | `PipelineSrv`, `ConfigProvider` |
| Durable producer | `acks=all`, idempotence by default | 679 | `ConfigProvider.buildProducerConfig` |
| Hide aborted records | `isolation.level=read_committed` | 98 | `ConfigProvider.buildConsumerConfig`, `FlinkSrv` |
| Keyless spread | explicit partition number | 480, 794 | `PipelineSrv.publish` |
| Rebalance protocol | `group.protocol=consumer` | 848 | `ConfigProvider.buildConsumerConfig` |
| Bounded poll | `max.poll.records=10` | 62 | `KafkaConstants.CST_MAX_POLL_RECORDS` |
| Share consumers | `share.acknowledgement.mode=explicit`, `share.acquire.mode=record_limit` | 932, 1206 | `ConfigProvider.buildShareConsumerConfig` |
| Share start position | group config `share.auto.offset.reset=earliest` | 932, 339 | `KafkaSandbox.configureShareGroupOffsetReset` |
| Single-broker share groups | share coordinator RF/min ISR = 1 | 932 | `EmbeddedBrokerLifecycle` |
| Group lag | `listGroups`, batched offsets | 1043, 709, 396 | `KafkaSandbox`, `ConsumerGroupMonitor` |
| DLT purge | `deleteRecords` | 107 | `KafkaSandbox.flushTopic` |

## Gaps and recommendations

These points were found while checking the code against the KIPs above. None blocks the sandbox; they matter when moving towards production.

1. **Stable `transactional.id` (KIP-98/KIP-447).** The random id prevents zombie fencing across restarts. In production, derive it from a stable identity (service name + pod ordinal) or use Spring's `transactionIdPrefix`.
2. **`unstable.api.versions.enable=true` on the embedded broker.** Needed for share groups before Kafka 4.2 only; with Kafka 4.4 it can be removed so that tests do not depend on unstable APIs.
3. **Share-group lag.** The dashboard filters share groups out. Kafka 4.2 added share-group lag; exposing it (e.g. with `Admin.listShareGroupOffsets`) would make share consumers observable and usable by lag-based autoscaling.
4. **Share DLQ (KIP-1191).** The client-side recoverer does not catch records archived after the delivery count limit. On a 4.4 broker with `share.version=2`, consider the broker-side DLQ (note the `dlq.` prefix rule).
5. **Long share processing (KIP-1222).** The tests already show `ShareAcknowledgment.renew()`; any real share listener with slow downstream calls should use it to avoid lock expiry and double processing.
6. **Single-node middleware image.** `Dockerfile.eda-middleware` does not lower `share.coordinator.state.topic.replication.factor` / `min.isr` to 1; share groups cannot be used against it as is. It runs Kafka 4.3.1 while the clients are 4.4 (compatible, but KIP-1191 and KIP-1323 need a 4.4 broker).
7. **KIP-848 hygiene.** Keep classic-only settings out of `extraConsumerProps`, YAML and examples; the illustrative YAML of the lifecycle guide is labelled accordingly.

## Sources & further reading

- [Apache Kafka — Consumer Rebalance Protocol (KIP-848)](https://kafka.apache.org/44/operations/consumer-rebalance-protocol/)
- [Apache Kafka — Transaction Protocol (KIP-890)](https://kafka.apache.org/44/operations/transaction-protocol/)
- [Apache Kafka — Group configs (share groups, KIP-1191)](https://kafka.apache.org/44/configuration/group-configs/)
- [Apache Kafka 4.0.0 release announcement](https://kafka.apache.org/blog/2025/03/18/apache-kafka-4.0.0-release-announcement/)
- [Apache Kafka 4.2.0 release announcement](https://kafka.apache.org/blog/2026/02/17/apache-kafka-4.2.0-release-announcement/)
- [Apache Kafka 4.4.0 release announcement](https://kafka.apache.org/blog/2026/10/22/apache-kafka-4.4.0-release-announcement/)
- [Apache Kafka 4.2 upgrade notes (share groups on fewer than 3 brokers)](https://kafka.incubator.apache.org/42/getting-started/upgrade/)
- KIP pages: [KIP-848](https://cwiki.apache.org/confluence/spaces/KAFKA/pages/217387038/KIP-848+The+Next+Generation+of+the+Consumer+Rebalance+Protocol), [KIP-1043](https://cwiki.apache.org/confluence/display/KAFKA/KIP-1043:+Administration+of+groups), [KIP-1191](https://cwiki.apache.org/confluence/display/KAFKA/KIP-1191%3A+Dead-letter+queues+for+share+groups), [KIP-1222](https://cwiki.apache.org/confluence/display/KAFKA/KIP-1222:+Acquisition+lock+timeout+renewal+in+share+consumer+explicit+mode), [KIP-1274](https://cwiki.apache.org/confluence/display/KAFKA/KIP-1274:+Deprecate+and+remove+support+for+Classic+rebalance+protocol+in+KafkaConsumer), [KIP-890](https://cwiki.apache.org/confluence/display/KAFKA/KIP-890:+Transactions+Server-Side+Defense)
- [Spring for Apache Kafka — Kafka Queues (share consumer)](https://docs.spring.io/spring-kafka/reference/4.1-SNAPSHOT/kafka/kafka-queues.html), [Spring for Apache Kafka 4.2.0 release](https://spring.io/blog/2026/11/19/spring-kafka-4)
- Related guides: [Classic Approach vs Share Groups](./kafka_classic_share.md), [Lifecycle & Operations](./lifecycle_and_operations.md), [Reliability & Delivery Semantics](./reliability_and_delivery_semantics.md), [Sandbox Guides](./sandbox_guides.md)
