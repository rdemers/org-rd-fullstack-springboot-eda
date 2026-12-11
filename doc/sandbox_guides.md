# Sandbox guides — Kafka, Flink and Hazelcast

> Part of the **Kafka Engineering Guide** of `org-rd-fullstack-springboot-eda`. See the [project README](../README.md).

**Scope:** documents the three embedded "sandbox" components — Kafka, Flink and Hazelcast — that this learning project runs in-process: their purpose, enable/disable flags, builder API, lifecycle, dashboards, and how Spring wires them as beans.

## Table of contents

- [Overview](#overview)
- [Kafka sandbox](#kafka-sandbox)
- [Flink sandbox](#flink-sandbox)
- [Hazelcast sandbox](#hazelcast-sandbox)
- [How this project wires the sandboxes](#how-this-project-wires-the-sandboxes)
- [Pitfalls & best practices](#pitfalls--best-practices)
- [Sources & further reading](#sources--further-reading)

## Overview

This project is a learning sandbox for event-driven architecture (EDA). To keep it self-contained — clone, run, observe — it **embeds** three infrastructure engines that would normally be external services:

| Engine | Embedded form | Role in the project |
|---|---|---|
| **Kafka** | `EmbeddedKafkaKraftBroker` (KRaft, in-process) | Event backbone: topics, DLTs, producers/consumers, transactional semantics. |
| **Flink** | `MiniCluster` (in-process JobManager + TaskManagers) | Stream processing: jobs, slots, metrics. |
| **Hazelcast** | Embedded member (in-process) | Distributed state: `IMap`s for the pipeline parameters, run stats and per-client locks (`IMap.tryLock`). The CP subsystem is available but disabled by default. |

Each engine is wrapped in a small **builder-style "sandbox"** class (`KafkaSandbox`, `FlinkSandbox`, `HazelcastSandbox`). Each sandbox:

- exposes a fluent `builder()` with an `autoStart(boolean)` flag;
- implements `AutoCloseable` with explicit `start()` / `stop()` lifecycle;
- is created as a Spring `@Bean` from a matching `@Configuration` class that reads `application.yml`;
- can be toggled on or off through a `…sandbox.enabled` flag;
- exposes a `getDashboardData()` method surfaced over REST by [`HealthController`](../src/main/java/org/rd/fullstack/springbooteda/controller/HealthController.java).

> **Production note.** As the [project README](../README.md) states: *"In this project, Kafka and Flink services, as well as an HSQLDB database, are embedded. In a production-grade architecture, these components should preferably be provided as external services."* The sandboxes are for local development, demos and integration tests — not for production workloads. The Kafka sandbox is the only one whose builder can be pointed at an external cluster (via `bootstrapServers(...)`), but the application's `KafkaConfig` does not use that option yet — see [External broker: current limitation](#external-broker-current-limitation).

```mermaid
flowchart LR
    subgraph App["Spring Boot application"]
        KC[KafkaConfig] --> KS[KafkaSandbox]
        FC[FlinkConfig] --> FS[FlinkSandbox]
        HC[HazelcastConfig] --> HS[HazelcastSandbox]
        HEALTH[HealthController]
    end
    KS -. getDashboardData .-> HEALTH
    FS -. getDashboardData .-> HEALTH
    HS -. getDashboardData .-> HEALTH
    KS --> BROKER[(Embedded KRaft broker)]
    FS --> MINI[(Flink MiniCluster)]
    HS --> MEMBER[(Hazelcast member)]
```

## Kafka sandbox

### What it is

[`KafkaSandbox`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/KafkaSandbox.java) is a self-contained Kafka environment built on Spring Kafka's `EmbeddedKafkaKraftBroker`. It manages a broker, a topic registry (each topic optionally paired with a Dead-Letter Topic), cached producers and `KafkaTemplate`s, programmatic **classic** listeners (with a `DefaultErrorHandler` + DLT recoverer) and **share** listeners (KIP-932, with a `ShareConsumerRecordRecoverer`), consumer-group offset administration, share-group configuration, topic purge, a lag monitor and a dashboard. It extends `AbstractTopicHandler` and implements `AutoCloseable`, so it works well in a `try (var sb = KafkaSandbox.builder()...build()) { ... }` block.

### Why embedded

It removes the need for any running Kafka infrastructure during development and tests. It is ideal for integration tests, transactional-behaviour validation and consumer-group simulation. It is explicitly **not** intended for performance benchmarking or production (caches grow unbounded and synchronization is coarse-grained).

### Enable / disable

```yaml
org:
  rd:
    fullstack:
      springbooteda:
        kafka:
          sandbox:
            enabled: true          # → builder.autoStart(true)
            clusters: 1            # forced to 1 (see gotchas)
            cluster-partitions: 16 # default partitions of broker-created topics only
            concurrency: 8         # listener container concurrency
```

The embedded broker is started with sandbox-friendly properties (see `EmbeddedBrokerLifecycle.buildBrokerProperties`): replication factor/min ISR 1 for `__consumer_offsets`, `__transaction_state` and `__share_group_state` (required for share groups on a single broker), `group.initial.rebalance.delay.ms=0`, `log.retention.hours=168` (so the DLTs read by the conciliation are not purged while the app runs), `auto.create.topics.enable` from `autoCreateTopic`, and `unstable.api.versions.enable=true` (only needed for share groups before Kafka 4.2; harmless with the Kafka 4.4 clients brought by Spring Boot 4.2).

The broker is selected by a `BrokerLifecycle` strategy at `build()` time:

- [`EmbeddedBrokerLifecycle`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/EmbeddedBrokerLifecycle.java) — in-process KRaft broker (default);
- [`ExternalBrokerLifecycle`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/ExternalBrokerLifecycle.java) — used when `bootstrapServers(url)` is set on the builder, to connect to a Docker/Confluent/MSK cluster.

### Key builder options

| Builder method | Default | Purpose |
|---|---|---|
| `autoStart(boolean)` | `false` | Start the broker immediately on `build()`. |
| `autoCreateTopic(boolean)` | `false` | Auto-create topics on the broker. |
| `bootstrapServers(String)` | `null` (embedded) | Switch to an external broker. |
| `clusterPartitions(int)` | `128` | Default partition count of topics created by the embedded broker itself (topics registered with `addTopic` use their own count). Ignored for external brokers. |
| `concurrency(int)` | `3` | Default listener concurrency (`application.yml` sets 8). |
| `clientProperties(Map)` | empty | Extra client properties (e.g. `security.protocol`, `sasl.*`) applied to the AdminClient (external broker) and every producer/consumer; never override sandbox or topic settings. |
| `clusters(int)` | `1` | **Deprecated no-op** — forced to 1. |
| `addTopic(name, …)` | — | Register a topic (+ optional DLT) in the registry; many overloads on `AbstractTopicHandler`. |

The richest `addTopic` overload accepts `name`, `dltName`, `partitions`, `replicas`, `retryAttempts`, `retryInterval`, key/value serializers, key/value deserializers and extra producer/consumer property maps. Each topic is modelled by the immutable [`TopicConfig`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/TopicConfig.java) record; transactional concerns (e.g. `transactional.id`) are modelled explicitly rather than hidden in property maps.

```java
KafkaSandbox sandbox = KafkaSandbox.builder()
    .autoStart(true)
    .addTopic("orders", "orders-dlt", 8, (short) 1)
    .build();

// Non-transactional producer / template.
KafkaTemplate<Object, Object> orders = sandbox.getKafkaTemplate("orders");
orders.send("orders", "order-1", "CREATED");

// Transactional template (cached by topic + transactional flag).
KafkaTemplate<Object, Object> payments = sandbox.getKafkaTemplate("payments", true);
payments.executeInTransaction(kt -> { kt.send("payments", "p-1", "INIT"); return null; });

// Programmatic listener with automatic DLT wiring.
sandbox.setupMessageListener("orders",
    (MessageListener<String, String>) rec -> System.out.println(rec.value()));
```

Classic consumers are configured by [`ConfigProvider`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/ConfigProvider.java) with `isolation.level=read_committed`, `enable.auto.commit=false`, `auto.offset.reset=earliest`, `max.poll.records=10` and **`group.protocol=consumer`** ([KIP-848](./kafka_kips.md#kip-848--next-generation-consumer-rebalance-protocol)). Share consumers get `share.acknowledgement.mode=explicit` and `share.acquire.mode=record_limit` ([KIP-1206](./kafka_kips.md#kip-1206--strict-max-records-for-share-consumers)). Producers get `acks=all`, `retries=5`, `linger.ms=1`, `request.timeout.ms=2000`, `max.block.ms=5000`; transactional ones also get a random `transactional.id` (`ks-trx-<UUID>`) and `enable.idempotence=true`.

`getProducer(topic, trx)` returns a **cached, shared** producer per `(topic, transactional)` pair (`initTransactions()` is called once at creation); a transactional producer must not be used by two threads at the same time — use `createProducer(topic, true)` for a dedicated, caller-owned instance. `getKafkaTemplate(topic, trx)` is cached the same way and is thread-safe. `getConsumer(...)` returns a cached `KafkaConsumer`, which is **not** thread-safe; `createConsumer(...)` returns a dedicated one. The error handler uses a `FixedBackOff` (the second argument counts *retries*, so `retryAttempts=1` means 1 original + 1 retry) and a `DeadLetterPublishingRecoverer` that resolves the DLT from each record's own topic.

Share-group and maintenance helpers:

```java
// Share listener (KIP-932): explicit acknowledgement; on exception the record is copied to
// the DLT of its topic and REJECTed (RELEASEd if the DLT publication fails).
sandbox.configureShareGroupOffsetReset("orders-workers");   // group config share.auto.offset.reset=earliest
sandbox.setupShareMessageListener("orders", "orders-workers",
    (AcknowledgingShareConsumerAwareMessageListener<String, String>) (rec, ack, consumer) -> {
        process(rec.value());
        ack.acknowledge();                                     // ACCEPT
    });

sandbox.publishToDlt("orders", record, cause);  // copy a record (headers copied) to the topic's DLT
sandbox.flushDLTForTopic("orders");             // delete every record of the topic's DLT
sandbox.seekConsumerGroupOffsets("orders", "group-a", Map.of(0, 42L)); // AdminClient, group must be empty
```

### Lifecycle

`start()` is idempotent and starts the broker (and creates the registered topics and DLTs); `stop()` (also via `close()`) closes the lag monitors, stops/destroys classic and share listener containers, closes cached consumers, flushes/destroys templates (and their producer factories) and producers, clears the caches, then stops the broker lifecycle (closes the `AdminClient` and destroys the embedded broker). A guard, `requireStarted()`, throws if methods are used before `start()`.

```mermaid
stateDiagram-v2
    [*] --> Built: builder().build()
    Built --> Started: start() / autoStart(true)
    Started --> Started: getProducer / getKafkaTemplate / setupMessageListener
    Started --> Stopped: stop() / close()
    Stopped --> [*]
```

### Dashboard & observability

`getDashboardData()` returns a [`KafkaDashboard`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/KafkaDashboard.java): cluster id/IP, broker count, controller, per-topic summaries and per-group lag (committed offsets vs. log-end offsets, for groups listed by `Admin.listGroups()` of type `CONSUMER` or `CLASSIC` — share groups are not included). It is exposed at `GET /api/kafkaDashboardData`. `getConsumerGroupMonitor()`, `getTopics()` and `seekConsumerGroupOffsets(...)` provide further introspection and offset control.

### Gotchas

- **Single cluster only.** `clusters(int)` is a deprecated no-op (a bug in `EmbeddedKafkaKraftBroker`); any value other than 1 is ignored with a warning.
- **Unbounded caches & coarse locking.** Producer/template/listener caches never shrink and several operations synchronize on `this`. Fine for dev/test, not for long-running use.
- **`seekConsumerGroupOffsets` uses the AdminClient** (`alterConsumerGroupOffsets`). It never joins the group, but Kafka rejects the change while the group has active members; offsets are clamped to `[0, log-end-offset]`.
- **`getErrorHandler(topic)` / `getShareConsumerRecordHandler(topic)` have a side effect** — they pre-create the non-transactional DLT template so listener threads never have to build it.
- **`configureShareGroupOffsetReset` sleeps 2 s** after `incrementalAlterConfigs` (`CST_SHARE_GROUP_CONFIG_PROPAGATION_MS`), a workaround for the embedded broker acknowledging the change before the share coordinator applies it.
- **`getBrokerMetrics()` is embedded-only** and throws `UnsupportedOperationException` against an external broker.

### External broker: current limitation

`KafkaSandbox.Builder.bootstrapServers(url)` (and `clientProperties(...)`) switch the sandbox to `ExternalBrokerLifecycle`, but [`config/KafkaConfig`](../src/main/java/org/rd/fullstack/springbooteda/config/KafkaConfig.java) **does not call them**: the application always starts the embedded broker, and `spring.kafka.bootstrap-servers` / `KAFKA_BOOTSTRAP_SERVERS` are not read by the sandbox. Setting `…kafka.sandbox.enabled=false` does not switch to an external cluster either: the sandbox is then simply not started, and the `consumerFactory`, `shareConsumerFactory` and `errorHandler` beans, which need a started sandbox, fail at startup. To target an external cluster (MSK, the `eda-middleware` image, …), add the builder call explicitly, for example:

```java
@Value("${spring.kafka.bootstrap-servers}")
private String bootstrapServers;

KafkaSandbox.builder()
    .bootstrapServers(bootstrapServers)   // → ExternalBrokerLifecycle
    .autoCreateTopic(true)                // or create the topics beforehand
    .addTopic(Constants.CST_TOPIC_KAFKA_REQ, ..., KafkaConstants.CST_NBR_TOPICS_PARTITIONS, (short) 3)
    ...
    .autoStart(true)
    .build();
```

## Flink sandbox

### What it is

[`FlinkSandbox`](../src/main/java/org/rd/fullstack/springbooteda/util/flink/FlinkSandbox.java) wraps an Apache Flink `MiniCluster` — an in-process cluster with a JobManager and a configurable number of TaskManagers and slots. It implements `AutoCloseable`, has thread-safe `start()`/`stop()`, and exposes the REST endpoint, cluster overview and job listing.

> This section covers the embedded **engine**. For the application-level **Flink processing path** of the operations pipeline — the optional route that sends requests through a Flink job which calls the processor, plus its checkpointing, Dead-Letter handling and pause/resume via savepoint — see the dedicated [Flink guide](./flink_guides.md). It also explains why that in-JVM design is **not** portable to a real Flink cluster.

### Why embedded

It lets you run Flink jobs and observe metrics with zero external infrastructure, suitable for local experimentation and integration tests. In production, Flink would be a standalone/YARN/Kubernetes cluster.

### Enable / disable

```yaml
flink:
  sandbox:
    enabled: true                 # → builder.autoStart(true)
    rest-port: 0                  # 0 = auto-select
    job-manager-port: 0           # 0 = auto-select
    task-manager-rpc-port: ""     # empty = auto-select; may be a range
    num-task-managers: 8          # application.yml value (builder default: 1)
    num-slots-per-task-manager: 8 # application.yml value (builder default: 4)
    active-metrics: false
```

These keys live under `org.rd.fullstack.springbooteda.flink.sandbox`. The pipeline job itself is configured under `org.rd.fullstack.springbooteda.flink.pipeline` (`parallelism: 8`, `checkpoint-interval-ms: 5000`, `restart-attempts: 3`, `restart-delay-ms: 5000`, `savepoint-dir: ./target/flink-savepoints`, `savepoint-timeout-sec: 60`, `status-timeout-sec: 10`) — see the [Flink guide](./flink_guides.md).

### Key builder options

| Builder method | Default | Purpose |
|---|---|---|
| `autoStart(boolean)` | `false` | Start the MiniCluster on `build()`. |
| `restPort(int)` | `0` | REST/UI port; 0 = auto. |
| `jobManagerPort(int)` | `0` | JobManager RPC port; 0 = auto. |
| `taskManagerRpcPort(String)` | `""` | TaskManager RPC port or range; empty = auto. |
| `numTaskManagers(int)` | `1` | Number of TaskManagers (must be > 0). |
| `numSlotsPerTaskManager(int)` | `4` | Task slots per TaskManager (must be > 0). |
| `activeMetrics(boolean)` | `false` | Register the Prometheus reporter. |
| `prometheusPort(int)` | `9249` | Port for the Prometheus reporter. |

```java
FlinkSandbox flink = FlinkSandbox.builder()
    .numTaskManagers(1)
    .numSlotsPerTaskManager(4)
    .autoStart(true)
    .build();

URI restApi = flink.getURI();              // submit jobs / query metrics here
FlinkDashboard dash = flink.getDashboardData();
```

`build()` throws `Exception` (the bean factory method propagates it). Ports are validated (0 = auto, otherwise 1–65535); a non-numeric `taskManagerRpcPort` is tolerated as a range.

### Lifecycle

`start()` constructs and starts a `MiniCluster` (idempotent via a `volatile` reference); `stop()`/`close()` closes it and nulls the reference. `getURI()`, `getDashboardData()` and other accessors call `requireStartedCluster()` and throw if not started.

### Dashboard & observability

`getDashboardData()` returns a [`FlinkDashboard`](../src/main/java/org/rd/fullstack/springbooteda/util/flink/FlinkDashboard.java) built from `requestClusterOverview()` and `listJobs()`: connected TaskManagers, total/available slots, running/finished/cancelled/failed job counts, Flink version/commit, and a per-job list (id, name, state, start time). Exposed at `GET /api/flinkDashboardData`. With `activeMetrics`, the cluster also serves Flink's own REST metrics endpoints (e.g. `/jobmanager/metrics`, `/jobs/overview`).

### Gotchas

- **Auto-selected ports** (the `0`/empty defaults) mean the REST UI port is not fixed; read it via `getURI()`.
- All dashboard/URI calls have a 30-second timeout and wrap interruption/execution/timeout failures in `IllegalStateException`.

## Hazelcast sandbox

### What it is

[`HazelcastSandbox`](../src/main/java/org/rd/fullstack/springbooteda/util/hazelcast/HazelcastSandbox.java) wraps an embedded Hazelcast instance. It can run as a `SERVER` member or as a `CLIENT` (see [`Mode`](../src/main/java/org/rd/fullstack/springbooteda/util/hazelcast/Mode.java)), configures the network/join, declares `IMap`s, and optionally enables the CP (Raft) subsystem. In this project it stores the pipeline parameters (`PipelineContext`, map `MAP-CTX`), the run stats (`StatsContext`, map `MAP-STATS`) and the per-client locks (`MAP-CLIENT-LOCKS`).

### Why embedded

It provides distributed state (maps) and distributed coordination primitives (CP subsystem / locks) in-process, so the EDA pipeline can keep shared context across components without an external Hazelcast cluster. In production, Hazelcast would be a real multi-member cluster (and the CP subsystem would require 3+ members).

### Enable / disable

```yaml
hazelcast:
  sandbox:
    enabled: true                 # → builder.autoStart(true), started in SERVER mode
    instance-name: springboot-eda-instance
    cluster-name: springboot-eda-cluster
    port: 5701
    port-count: 20
    port-auto-increment: true
    join:
      multicast: { enabled: false }
      tcp-ip: { enabled: true, members: localhost:5701 }
    cp-subsystem:
      cp-member-count: 0          # 0 = CP subsystem disabled (session settings unused)
      session-heartbeat-interval-seconds: 5
      session-time-to-live-seconds: 300
```

The per-client locks are plain `IMap` key locks (`IMap.tryLock(personId, 30, SECONDS)` in `PipelineSrv.handle()`), which work without the CP subsystem. `FencedLock` (CP) would only be available with `cp-member-count ≥ 1`.

### Key builder options

| Builder method | Purpose |
|---|---|
| `mode(Mode)` | `SERVER` (embedded member) or `CLIENT`. |
| `instanceName` / `clusterName` | Instance and cluster identity. |
| `port` / `portCount` / `portAutoIncrement` | Network port range. |
| `multicastEnabled(boolean)` | Multicast member discovery. |
| `tcpIpEnabled(boolean)` / `tcpIpMembers(String)` | TCP/IP member discovery. |
| `addMap(String)` | Register an `IMap` (`MapConfig`). |
| `cpMemberCount(int)` | CP subsystem size — see gotchas. |
| `sessionHeartbeatIntervalSeconds` / `sessionTimeToLiveSeconds` | CP session tuning (only applied when `cpMemberCount > 0`). |
| `autoStart(boolean)` | Start on `build()` (in the configured `mode`). |

```java
HazelcastSandbox hz = HazelcastSandbox.builder()
    .mode(Mode.SERVER)
    .addMap("pipeline-context")
    .cpMemberCount(1)               // 1 = UNSAFE mode, local testing only
    .autoStart(true)
    .build();

IMap<String, Object> ctx = hz.getMap("pipeline-context");
CPSubsystem cp = hz.getCPSubsystem();
```

### Lifecycle

`start(Mode)` creates either a server member (`Hazelcast.getOrCreateHazelcastInstance`) or a client (`HazelcastClient.newHazelcastClient`), guarded by a `volatile` reference and idempotent. `stop()`/`close()` calls `shutdown()`. `getMap`, `getCPSubsystem`, `getHazelcastInstance` and `getDashboardData` all call `requireStarted()`.

### Dashboard & observability

`getDashboardData()` returns a [`HazelcastDashboard`](../src/main/java/org/rd/fullstack/springbooteda/util/hazelcast/HazelcastDashboard.java): instance/cluster name, cluster state and time, member list, per-map stats (owned/backup entries, hits, operation counts, locked entries, heap cost, timestamps) and partition info (total/local partitions, cluster-safe / local-member-safe / migration-in-progress). Exposed at `GET /api/hazelcastDashboardData`.

### Gotchas

- **CP member count semantics:** `0` disables CP (no `FencedLock`); `1` is **UNSAFE** mode (local testing only); `3+` is strict Raft mode (mandatory for production).
- **DevTools class-loading.** The builder pins Hazelcast's (de)serialization to the current context classloader. Without this, Spring Boot DevTools' `RestartClassLoader` causes `ClassCastException` on `IMap` values whose types share a name but differ in loader.
- **Map miss-count** in stats is hard-coded to `0` (`LocalMapStats` does not expose it on a local member).

## How this project wires the sandboxes

Each sandbox is created as a Spring `@Bean` from a `@Configuration` class under [`config/`](../src/main/java/org/rd/fullstack/springbooteda/config/), which binds `application.yml` values via `@Value` and passes the `…sandbox.enabled` flag to `autoStart(...)`:

| Engine | Sandbox class | Config class | `enabled` flag |
|---|---|---|---|
| Kafka | [`KafkaSandbox`](../src/main/java/org/rd/fullstack/springbooteda/util/kafka/KafkaSandbox.java) | [`KafkaConfig`](../src/main/java/org/rd/fullstack/springbooteda/config/KafkaConfig.java) | `…kafka.sandbox.enabled` |
| Flink | [`FlinkSandbox`](../src/main/java/org/rd/fullstack/springbooteda/util/flink/FlinkSandbox.java) | [`FlinkConfig`](../src/main/java/org/rd/fullstack/springbooteda/config/FlinkConfig.java) | `…flink.sandbox.enabled` |
| Hazelcast | [`HazelcastSandbox`](../src/main/java/org/rd/fullstack/springbooteda/util/hazelcast/HazelcastSandbox.java) | [`HazelcastConfig`](../src/main/java/org/rd/fullstack/springbooteda/config/HazelcastConfig.java) | `…hazelcast.sandbox.enabled` |

Notable wiring details:

- **`KafkaConfig`** registers the project topics (`APP-Kafka-Requests` and `APP-Flink-requests`, 8 partitions, 1 replica, each with a `-dlt` companion) and defines the Spring Kafka beans built from the sandbox: `consumerFactory` (`DefaultKafkaConsumerFactory` from `buildConsumerConfig()`), `shareConsumerFactory` (`DefaultShareConsumerFactory` from `buildShareConsumerConfig()`), `kafkaListenerContainerFactory` (`ConcurrentKafkaListenerContainerFactory`, `MANUAL_IMMEDIATE`, concurrency from the sandbox, error handler below — so `@KafkaListener` works), `shareKafkaListenerContainerFactory` (`ShareKafkaListenerContainerFactory`, `ShareAckMode.MANUAL`, share recoverer below), `errorHandler` (`kafkaSandbox.getErrorHandler(CST_TOPIC_KAFKA_REQ)`) and `shareConsumerRecordHandler` (`kafkaSandbox.getShareConsumerRecordHandler(CST_TOPIC_KAFKA_REQ)`). It does **not** declare a `KafkaTemplate`/`ProducerFactory` bean: producers and templates are obtained from `KafkaSandbox` (`getKafkaTemplate(...)`). Because these beans exist, Spring Boot's Kafka auto-configuration backs off and the `spring.kafka.*` section of `application.yml` is not the effective configuration.
- **`FlinkConfig`** maps the YAML ports/TM/slot/metrics values onto the builder.
- **`HazelcastConfig`** always builds in `Mode.SERVER` and registers the three project maps (`CST_MAPNAME_CTX` for pipeline parameters, `CST_MAPNAME_STATS` for run stats/state, and `CST_MAPNAME_CLIENT_LOCKS` for the per-client locks used to serialize balance updates).
- **[`HealthController`](../src/main/java/org/rd/fullstack/springbooteda/controller/HealthController.java)** autowires all three sandboxes and exposes `GET /api/kafkaDashboardData`, `/api/flinkDashboardData`, `/api/hazelcastDashboardData`, plus liveness/readiness toggles.

## Pitfalls & best practices

- **Sandboxes are not production.** Per the README, treat Kafka/Flink/Hazelcast as external services in production. Only `KafkaSandbox` supports an external broker (`bootstrapServers(...)`), and it must be wired explicitly in `KafkaConfig` (see [External broker: current limitation](#external-broker-current-limitation)).
- **Always release resources.** All three implement `AutoCloseable`; rely on Spring bean destruction (or `try`-with-resources in tests) so brokers/clusters/members shut down cleanly.
- **Respect the started guard.** Calling sandbox methods before `start()` throws `IllegalStateException`.
- **Kafka:** prefer `MANUAL_IMMEDIATE` ack mode for at-least-once; use transactional templates for exactly-once-style publishing; remember `clusters` is capped at 1 and caches are unbounded.
- **Flink:** ports auto-select by default — discover the REST endpoint via `getURI()` rather than assuming `8081`.
- **Hazelcast:** use `cpMemberCount >= 3` for any real CP guarantee; the project disables CP by default (`0`), and `1` (UNSAFE mode) is for local testing only. Keep the context-classloader pinning in mind when running under DevTools.
- For broader Kafka operational guidance, see the thematic guides: [Lifecycle & Operations](./lifecycle_and_operations.md) (rebalance, pause/stop, graceful shutdown) and [Reliability & Delivery Semantics](./reliability_and_delivery_semantics.md) (delivery guarantees, acks, retries/DLT).

## Sources & further reading

- [Flink guide](./flink_guides.md) — the application-level Flink processing path (option, checkpointing, DLT, pause/resume, in-JVM vs. cluster caveats).
- [Project README](../README.md) — overall project description and the embedded-vs-external production note.
