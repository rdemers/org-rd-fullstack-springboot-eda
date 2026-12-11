# Guides Docker

> Partie du **Guide Kafka Engineering** de `org-rd-fullstack-springboot-eda`. Voir le [LISEZ_MOI du projet](./LISEZ_MOI.md) et les [guides du sandbox](./guides_sandbox.md).

**Portée :** image Docker et instructions d'utilisation pour les trois composants « sandbox » intégrés — Kafka, Flink et Hazelcast. L'image Docker peut être utilisée de différentes façons selon les besoins.

## Table des matières

* [Image Docker](#image-docker)
* [Docker pour exécuter l'application](#docker-pour-exécuter-lapplication)
* [Docker comme outils de développement](#docker-comme-outils-de-développement)
* [Docker alternative](#docker-alternative)
* [Sources et documentation complémentaire](#sources-et-documentation-complémentaire)

## Image Docker

L'image Docker et sa documentation technique sont disponibles ici :

* [Docker Hub](https://hub.docker.com/repositories/rdemers)
* [Dockerfile](../../Dockerfile)

L'image Docker **intègre** trois moteurs d'infrastructure qui seraient normalement exécutés comme des services externes :

| Moteur        | Forme intégrée                                        | Rôle dans le projet                                                                       |
| ------------- | ----------------------------------------------------- | ----------------------------------------------------------------------------------------- |
| **Kafka**     | `EmbeddedKafkaKraftBroker` (KRaft, in-process)        | Bus d'événements : topics, DLT, producteurs/consommateurs et sémantique transactionnelle. |
| **Flink**     | `MiniCluster` (JobManager + TaskManagers, in-process) | Traitement des flux : jobs, slots et métriques.                                           |
| **Hazelcast** | Membre intégré (in-process)                           | État distribué : `IMap` pour le contexte du pipeline (`MAP-CTX`), les statistiques (`MAP-STATS`) et les verrous par client (`MAP-CLIENT-LOCKS`, `IMap.tryLock`). Le sous-système CP est désactivé par défaut (`cp-member-count: 0`). |

### Docker pour exécuter l'application

Pour simplement exécuter l'image Docker :

```bash
docker run -it \
  -p 8080:8080 \
  -p 8081:8081 \
  org-rd-fullstack/springboot-eda:your-tag-name
```

L'application est alors accessible via les ports exposés pour l'application (`8080`) et la gestion/Actuator (`8081`). Utilisez l'étiquette que vous avez construite (voir le [LISEZ_MOI](./LISEZ_MOI.md#docker--guide-de-démarrage)); la construction Maven produit quant à elle `springboot-eda-unspecified.jar`.

### Docker comme outils de développement

La même image Docker peut également être utilisée comme environnement de développement et de test afin d'accéder aux composants Kafka, Flink et Hazelcast intégrés. Pour accéder directement à ces services depuis l'hôte, activez le **réseau de l'hôte (`host networking`)** dans Docker Desktop, comme illustré ci-dessous :

![Docker-Network-Settings](../asserts/docker-network-settings.png)

Exécutez ensuite l'image avec le réseau de l'hôte activé :

```bash
docker run --network host -it \
  org-rd-fullstack/springboot-eda:unspecified
```

Lorsque le réseau de l'hôte est activé, le conteneur partage l'espace de noms réseau de l'hôte. Les outils de développement exécutés sur l'hôte peuvent ainsi accéder aux services exposés par l'application.

## Docker alternative

Ce projet contient également un Dockerfile qui permet de construire une image Docker avec les services externes seulement : **PostgreSQL** (`5432`), **Kafka** (`9092`, KRaft à un seul nœud, Apache Kafka 4.3.1), **Hazelcast** (`5701`) et **Flink** (RPC du JobManager `6123`, REST/UI `8081`), supervisés par `supervisord`.

Le fichier de construction : [Dockerfile.eda-middleware](../../Dockerfile.eda-middleware)

Points à garder en tête :

* Le port REST de Flink du middleware (`8081`) est le même que le port de gestion de l'application. Ne publiez pas les deux sur le même port de l'hôte; remappez l'un d'eux (p. ex. `-p 18081:8081`).
* Le broker n'a qu'un seul nœud. Son `server.properties` fixe à 1 le facteur de réplication de `__consumer_offsets` et `__transaction_state`, mais **pas** `share.coordinator.state.topic.replication.factor` / `share.coordinator.state.topic.min.isr`. Apache Kafka exige que ces deux valeurs soient abaissées à 1 sur les grappes de moins de 3 brokers avant d'utiliser les share groups ([KIP-932](./kip_kafka.md#kip-932--files-dattente-pour-kafka-share-groups)); ajoutez-les si vous testez des share consumers contre cette image. Le broker embarqué du sandbox les fixe déjà.
* L'application ne bascule pas automatiquement vers cette image : le [`KafkaConfig`](../../src/main/java/org/rd/fullstack/springbooteda/config/KafkaConfig.java) actuel démarre toujours le broker embarqué (voir [Guides du sandbox](./guides_sandbox.md#broker-externe--limite-actuelle)), et l'application utilise HSQLDB, pas PostgreSQL.

## Sources et documentation complémentaire

* [guides du sandbox](./guides_sandbox.md) — Documentation au niveau de l'application pour les sandboxes Kafka, Flink et Hazelcast.

