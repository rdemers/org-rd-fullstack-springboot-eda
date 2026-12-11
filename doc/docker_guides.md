# Docker Guides

> Part of the **Kafka Engineering Guide** for `org-rd-fullstack-springboot-eda`. See the [project README](../README.md).

**Scope:** Docker image and usage instructions for the three embedded "sandbox" components — Kafka, Flink, and Hazelcast. The Docker image can be used in different ways depending on your needs.

## Table of Contents

* [Docker Image](#docker-image)
* [Docker to Run the Application](#docker-to-run-the-application)
* [Docker to Use as Development Tools](#docker-to-use-as-development-tools)
* [Docker alternative](#docker-alternative)
* [Sources & Further Reading](#sources--further-reading)

## Docker Image

The Docker image and its technical documentation can be found here:

* [Docker Hub](https://hub.docker.com/repositories/rdemers)
* [Dockerfile](../Dockerfile)
* [Dockerfile.eda-middleware](../Dockerfile.eda-middleware)

The Docker image **embeds** three infrastructure engines that would normally run as external services:

| Engine        | Embedded Form                                        | Role in the Project                                                                 |
| ------------- | ---------------------------------------------------- | ----------------------------------------------------------------------------------- |
| **Kafka**     | `EmbeddedKafkaKraftBroker` (KRaft, in-process)       | Event backbone: topics, DLTs, producers/consumers, and transactional semantics.     |
| **Flink**     | `MiniCluster` (in-process JobManager + TaskManagers) | Stream processing: jobs, slots, and metrics.                                        |
| **Hazelcast** | Embedded member (in-process)                         | Distributed state: `IMap`s for the pipeline context (`MAP-CTX`), the stats (`MAP-STATS`) and the per-client locks (`MAP-CLIENT-LOCKS`, `IMap.tryLock`). The CP subsystem is disabled by default (`cp-member-count: 0`). |

### Docker to Run the Application

To simply run the Docker image:

```bash
docker run -it \
  -p 8080:8080 \
  -p 8081:8081 \
  org-rd-fullstack/springboot-eda:your-tag-name
```

The application is then accessible through the exposed application (`8080`) and management/Actuator (`8081`) ports. Use the tag you built (see the [README](../README.md#docker--getting-started)); the Maven build itself produces `springboot-eda-unspecified.jar`.

### Docker to Use as Development Tools

The same Docker image can also be used as a development and testing environment for accessing the embedded Kafka, Flink, and Hazelcast components. To access these services directly from the host, enable **host networking** in Docker Desktop, as shown below:

![Docker-Network-Settings](./asserts/docker-network-settings.png)

Then run the image with host networking enabled:

```bash
docker run --network host -it \
  org-rd-fullstack/springboot-eda:unspecified
```

With host networking enabled, the container shares the host's network namespace, allowing development tools running on the host to access the services exposed by the application.

## Docker alternative

This project also includes a Dockerfile that can be used to build a Docker image containing only the external services: **PostgreSQL** (`5432`), **Kafka** (`9092`, single-node KRaft, Apache Kafka 4.3.1), **Hazelcast** (`5701`) and **Flink** (JobManager RPC `6123`, REST/UI `8081`), supervised by `supervisord`.

Construction file: [Dockerfile.eda-middleware](../Dockerfile.eda-middleware)

Points to keep in mind:

* The middleware's Flink REST port (`8081`) is the same as the application's management port. Do not publish both on the same host port; remap one of them (e.g. `-p 18081:8081`).
* The broker is single-node. Its `server.properties` sets the replication factor of `__consumer_offsets` and `__transaction_state` to 1, but **not** `share.coordinator.state.topic.replication.factor` / `share.coordinator.state.topic.min.isr`. Apache Kafka requires both to be lowered to 1 on clusters of fewer than 3 brokers before share groups ([KIP-932](./kafka_kips.md#kip-932--queues-for-kafka-share-groups)) are used, so add them if you test share consumers against this image. The embedded sandbox broker already sets them.
* The application does not switch to this image automatically: the current [`KafkaConfig`](../src/main/java/org/rd/fullstack/springbooteda/config/KafkaConfig.java) always starts the embedded broker (see [Sandbox Guides](./sandbox_guides.md#external-broker-current-limitation)), and the application uses HSQLDB, not PostgreSQL.

## Sources & Further Reading

* [Sandbox Guides](./sandbox_guides.md) — Application-level documentation for the Kafka, Flink, and Hazelcast sandboxes.