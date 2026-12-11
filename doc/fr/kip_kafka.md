# KIP Kafka utilisés par ce projet

> Fait partie du **Kafka Engineering Guide** de `org-rd-fullstack-springboot-eda`. Voir le [LISEZ_MOI du projet](./LISEZ_MOI.md). English version: [Kafka KIPs used by this project](../kafka_kips.md).

**Portée :** les Kafka Improvement Proposals (KIP) sur lesquels ce projet s'appuie réellement, et ceux qui touchent directement les patrons EDA décrits dans ce guide. Pour chaque KIP : ce qu'il change, la version de Kafka à partir de laquelle il est utilisable, où il apparaît dans le code et ce qu'il faut surveiller. Le guide se termine par les écarts et recommandations relevés en confrontant le code à ces KIP.

## Table des matières

- [Qu'est-ce qu'un KIP, et quelle version de Kafka ce projet utilise](#quest-ce-quun-kip-et-quelle-version-de-kafka-ce-projet-utilise)
- [Tableau récapitulatif](#tableau-récapitulatif)
- [Fondations de la plateforme](#fondations-de-la-plateforme)
- [Producteur, transactions et partitionnement](#producteur-transactions-et-partitionnement)
- [Groupes de consommateurs et rééquilibrage](#groupes-de-consommateurs-et-rééquilibrage)
- [Share groups (files d'attente pour Kafka)](#share-groups-files-dattente-pour-kafka)
- [API Admin utilisées par le sandbox](#api-admin-utilisées-par-le-sandbox)
- [Observabilité](#observabilité)
- [KIP de Kafka Streams (pertinents, non utilisés)](#kip-de-kafka-streams-pertinents-non-utilisés)
- [Comment ce projet l'applique](#comment-ce-projet-lapplique)
- [Écarts et recommandations](#écarts-et-recommandations)
- [Sources et lectures complémentaires](#sources-et-lectures-complémentaires)

## Qu'est-ce qu'un KIP, et quelle version de Kafka ce projet utilise

Un **KIP** (*Kafka Improvement Proposal*) est le document de conception par lequel tout changement significatif d'Apache Kafka — nouveau protocole, API publique, configuration, valeur par défaut — est discuté, voté et suivi. Le numéro de KIP est donc la façon la plus précise de nommer un comportement de Kafka : « KIP-848 » en dit plus que « le nouveau consommateur ». Un KIP *accepté* n'est pas forcément utilisable : vérifiez toujours la version dans laquelle il a été livré et sa maturité (accès anticipé, préversion, GA/prêt pour la production).

Versions en jeu dans ce projet :

| Composant | Version de Kafka | Origine |
| --- | --- | --- |
| Clients Kafka (producteur, consommateur, share consumer, admin) | **4.4** | BOM Spring Boot 4.2.0 → Spring for Apache Kafka 4.2 → `kafka-clients` 4.4.0 |
| Broker embarqué (`EmbeddedKafkaKraftBroker`) | **4.4** | `spring-kafka-test`, même version de Kafka que les clients |
| Broker de l'image Docker `eda-middleware` | **4.3.1** | `KAFKA_VERSION` dans [`Dockerfile.eda-middleware`](../../Dockerfile.eda-middleware) |
| Source Kafka de Flink | résolue par Maven (BOM) | `flink-connector-kafka` 5.0.0-2.2 |

> Confirmez les versions résolues avec `mvn dependency:tree -Dincludes=org.apache.kafka`. Un KIP qui exige le support du broker (KIP-848, KIP-932, KIP-1191, …) n'est disponible que si **le client et le broker** sont suffisamment récents.

## Tableau récapitulatif

Statut dans ce projet : **Utilisé** = actif dans le code; **Implicite** = le projet en dépend sans le configurer; **Pertinent** = non utilisé, mais il modifie un patron abordé dans le guide.

| KIP | Sujet | Kafka | Statut | Où |
| --- | --- | --- | --- | --- |
| [KIP-500](#kip-500--kraft-kafka-sans-zookeeper) / KIP-833 | KRaft, ZooKeeper retiré | 3.3 GA, 4.0 KRaft seulement | Implicite | `EmbeddedKafkaKraftBroker`, image middleware |
| [KIP-896](#kip-896--retrait-des-anciennes-versions-du-protocole) | Anciennes versions du protocole client retirées | 4.0 | Implicite | Compatibilité client/broker |
| [KIP-1043](#kip-1043--administration-des-groupes) | `Admin.listGroups()`, `GroupType`, `GroupState` | 4.0 | Utilisé | `KafkaSandbox.calculateConsumerGroupsLag`, `ConsumerGroupMonitor` |
| [KIP-98](#kip-98--producteur-idempotent-et-transactions) | Producteur idempotent, transactions, `read_committed` | 0.11 | Utilisé | `PipelineSrv.publish`, `ConfigProvider` |
| [KIP-679](#kip-679--garantie-de-livraison-la-plus-forte-par-défaut) | `acks=all` + idempotence par défaut | 3.0 | Implicite | `ConfigProvider.buildProducerConfig` |
| [KIP-447](#kip-447--extensibilité-du-producteur-pour-lexactly-once) | Exclusion EOS par les métadonnées du groupe | 2.5 | Pertinent | Non utilisé (pas de consume-transform-produce) |
| [KIP-890](#kip-890--défense-des-transactions-côté-serveur) | Défense des transactions côté serveur (TV2) | 4.0 | Implicite | Publication transactionnelle |
| [KIP-480](#kip-480-et-kip-794--partitionneur-sticky) / KIP-794 | Partitionneur sticky pour les messages sans clé | 2.4 / 3.3 | Contourné | Partition explicite en round-robin dans `PipelineSrv.publish` |
| [KIP-62](#kip-62-kip-345-kip-429-kip-735--briques-du-protocole-classic) | `max.poll.interval.ms`, heartbeat en arrière-plan | 0.10.1 | Implicite | Dimensionnement `max.poll.records=10` |
| [KIP-345](#kip-62-kip-345-kip-429-kip-735--briques-du-protocole-classic) | Static membership (`group.instance.id`) | 2.3 | Pertinent | Recommandé sur EKS |
| [KIP-429](#kip-62-kip-345-kip-429-kip-735--briques-du-protocole-classic) | Rééquilibrage coopératif incrémental | 2.4 | Pertinent | Protocole classic seulement |
| [KIP-735](#kip-62-kip-345-kip-429-kip-735--briques-du-protocole-classic) | `session.timeout.ms` par défaut à 45 s | 3.0 | Pertinent | Protocole classic seulement |
| [KIP-848](#kip-848--protocole-de-rééquilibrage-nouvelle-génération) | Protocole de rééquilibrage nouvelle génération | 4.0 GA | **Utilisé** | `group.protocol=consumer` dans `ConfigProvider` |
| [KIP-1237 / KIP-1274](#kip-1237-et-kip-1274--vers-la-fin-du-protocole-classic) | Le protocole classic sur la voie de sortie | 4.3 | Pertinent | Propriétés du broker embarqué |
| [KIP-932](#kip-932--files-dattente-pour-kafka-share-groups) | Share groups (files d'attente pour Kafka) | 4.0 accès anticipé, 4.1 préversion, **4.2 prêt pour la production** | **Utilisé** | Fabriques share, listeners share, tests T2100/T2200 |
| [KIP-1206](#kip-1206--limite-stricte-de-messages-pour-les-share-consumers) | `share.acquire.mode=record_limit` | 4.2 | **Utilisé** | `ConfigProvider.buildShareConsumerConfig` |
| [KIP-1222](#kip-1222--renouvellement-du-verrou-dacquisition-renew) | Acquittement `RENEW` | 4.2 | Utilisé (tests) | `ack.renew()` dans `T2200_KafkaManuel_UT_Tests` |
| [KIP-1191](#kip-1191--files-de-lettres-mortes-pour-les-share-groups) | DLQ côté broker pour les share groups | 4.4 | Pertinent | Recoverer DLT maison utilisé à la place |
| [KIP-1240 / KIP-1323](#kip-1240-et-kip-1323--administration-des-share-groups) | Configurations des share groups / initialisation des offsets | 4.3 / 4.4 | Pertinent | `configureShareGroupOffsetReset` |
| [KIP-107](#kip-107-kip-339-kip-396-kip-709--api-admin) | `Admin.deleteRecords` | 0.11 | Utilisé | `KafkaSandbox.flushTopic` |
| [KIP-339](#kip-107-kip-339-kip-396-kip-709--api-admin) | `Admin.incrementalAlterConfigs` | 2.3 | Utilisé | `configureShareGroupOffsetReset` |
| [KIP-396](#kip-107-kip-339-kip-396-kip-709--api-admin) | `alterConsumerGroupOffsets`, `listOffsets` | 2.5 | Utilisé | `seekConsumerGroupOffsets`, lag |
| [KIP-709](#kip-107-kip-339-kip-396-kip-709--api-admin) | `listConsumerGroupOffsets` groupé | 3.3 | Utilisé | Calcul du lag |
| [KIP-714](#kip-714--métriques-et-observabilité-des-clients) | Métriques client poussées vers le broker | 3.7 | Pertinent | Observabilité |
| [KIP-1071 / KIP-1034](#kip-de-kafka-streams-pertinents-non-utilisés) | Protocole de rééquilibrage Streams / DLQ Streams | 4.2 | Pertinent | Kafka Streams non utilisé |

## Fondations de la plateforme

### KIP-500 — KRaft (Kafka sans ZooKeeper)

**Ce qu'il change.** KIP-500 remplace ZooKeeper par un quorum de métadonnées fondé sur Raft (KRaft) exécuté par des contrôleurs Kafka; les métadonnées de la grappe vivent dans le topic interne `__cluster_metadata`. KRaft a été déclaré prêt pour la production dans Kafka 3.3 (KIP-833), et **Kafka 4.0 a retiré complètement le mode ZooKeeper**.

**Dans ce projet.** Le broker embarqué est un `EmbeddedKafkaKraftBroker` de Spring Kafka (voir [`EmbeddedBrokerLifecycle`](../../src/main/java/org/rd/fullstack/springbooteda/util/kafka/EmbeddedBrokerLifecycle.java)) et l'image middleware exécute un nœud unique avec `process.roles=broker,controller`. `__cluster_metadata` fait partie des noms réservés refusés par [`TopicConfig`](../../src/main/java/org/rd/fullstack/springbooteda/util/kafka/TopicConfig.java). Un détail propre à KRaft apparaît dans [`BrokerLifecycle.syncTopic`](../../src/main/java/org/rd/fullstack/springbooteda/util/kafka/BrokerLifecycle.java) : `createTopics()` se termine lorsque le *contrôleur* a validé le topic, mais les métadonnées du broker sont mises à jour de façon asynchrone; le sandbox interroge donc `listTopics()` jusqu'à ce que les nouveaux topics soient visibles.

### KIP-896 — Retrait des anciennes versions du protocole

Kafka 4.0 a retiré les versions d'API du protocole client antérieures à Kafka 2.1. Les clients 4.x ne peuvent pas communiquer avec des brokers plus anciens que 2.1, et inversement. Sans objet pour le broker embarqué, mais à vérifier avant de pointer le sandbox vers une grappe d'entreprise existante.

### KIP-1043 — Administration des groupes

KIP-1043 fait d'`Admin.listGroups()` la seule façon de lister **tous** les groupes (classic, consumer, share, streams), chacun avec un `GroupType`, et remplace `ConsumerGroupState` par un `GroupState` unifié (méthodes `groupState()`). Le sandbox utilise exactement cette API : `calculateConsumerGroupsLag(...)` liste tous les groupes et conserve `GroupType.CONSUMER` et `GroupType.CLASSIC`, et le tableau de bord comme [`ConsumerGroupMonitor`](../../src/main/java/org/rd/fullstack/springbooteda/util/kafka/ConsumerGroupMonitor.java) lisent `ConsumerGroupDescription.groupState()`. Les share groups sont listés mais volontairement exclus du calcul du lag (leur progression n'est pas un offset validé; voir [KIP-932](#kip-932--files-dattente-pour-kafka-share-groups)).

## Producteur, transactions et partitionnement

### KIP-98 — Producteur idempotent et transactions

**Ce qu'il change.** KIP-98 (Kafka 0.11) a introduit le producteur idempotent (identifiant de producteur + numéros de séquence par partition, pour que les nouvelles tentatives ne créent pas de doublons) et les transactions (`transactional.id`, `initTransactions` / `beginTransaction` / `commitTransaction`, marqueurs de transaction, et niveau d'isolation `read_committed` pour les consommateurs).

**Dans ce projet.** [`PipelineSrv.publish()`](../../src/main/java/org/rd/fullstack/springbooteda/srv/PipelineSrv.java) envoie tout un lot dans un seul `KafkaTemplate.executeInTransaction(...)`; [`ConfigProvider.buildTransactionalProducerConfig`](../../src/main/java/org/rd/fullstack/springbooteda/util/kafka/ConfigProvider.java) fixe `transactional.id` et `enable.idempotence=true`; chaque consommateur (et la `KafkaSource` Flink) lit avec `isolation.level=read_committed`. Voir [Sémantiques de livraison et fiabilité](./semantiques_livraison_et_fiabilite.md#transactions-kafka-et-lecture-traitement-écriture).

**À surveiller.** Le sandbox utilise un `transactional.id` **aléatoire** (`ks-trx-<UUID>`) par template/producteur. Cela donne des écritures atomiques, mais aucune exclusion d'un producteur « zombie » entre redémarrages, ce qui exige un identifiant *stable* par producteur logique.

### KIP-679 — Garantie de livraison la plus forte par défaut

Depuis Kafka 3.0, les producteurs utilisent par défaut `acks=all` et `enable.idempotence=true` (l'idempotence est désactivée silencieusement si un réglage incompatible est fourni, p. ex. `acks=1` ou `max.in.flight.requests.per.connection > 5`). [`ConfigProvider.buildProducerConfig`](../../src/main/java/org/rd/fullstack/springbooteda/util/kafka/ConfigProvider.java) fixe `acks=all` et `retries=5`, qui sont compatibles; **les producteurs non transactionnels du sandbox (y compris les templates de DLT) sont donc idempotents grâce à ce défaut**, même si le code ne fixe pas `enable.idempotence`.

### KIP-447 — Extensibilité du producteur pour l'exactly-once

KIP-447 (Kafka 2.5) permet d'exclure un producteur transactionnel au moyen des **métadonnées du groupe de consommateurs** (`sendOffsetsToTransaction(offsets, consumer.groupMetadata())`) au lieu d'exiger un `transactional.id` par partition d'entrée. C'est la base de l'`exactly_once_v2` de Kafka Streams et des transactions gérées par conteneur de Spring Kafka. **Non utilisé ici :** le pipeline n'est pas un flux Kafka-vers-Kafka de type consume-transform-produce; le consommateur écrit dans une base de données et acquitte manuellement (at-least-once + idempotence). Il devient pertinent si une étape republie un jour vers Kafka depuis un listener.

### KIP-890 — Défense des transactions côté serveur

KIP-890 protège les transactions contre les transactions suspendues (*hanging transactions*) et contre les messages écrits dans la mauvaise transaction. Sa seconde phase (« Transactions V2 », Kafka 4.0, contrôlée par la fonctionnalité `transaction.version`) incrémente l'époque du producteur à chaque transaction et supprime l'aller-retour distinct `AddPartitionsToTxn`. Les clients 4.x l'utilisent automatiquement lorsque le broker l'a activée; la publication transactionnelle de `PipelineSrv` en profite donc sans modification du code. Une transaction suspendue est particulièrement nuisible ici, car elle bloque chaque consommateur `read_committed` (le listener et la source Flink) au dernier offset stable.

### KIP-480 et KIP-794 — Partitionneur sticky

Depuis Kafka 2.4 (KIP-480), les messages **sans clé** ne sont pas répartis un par un : le partitionneur par défaut reste sur une partition jusqu'à ce que le lot soit plein ou envoyé, puis passe à la suivante; KIP-794 (Kafka 3.3) a rendu la répartition plus uniforme et sensible à la charge. La conséquence pour ce projet est directe : tout le lot sans clé de `PipelineSrv.publish()` est envoyé dans **une seule transaction**; le partitionneur sticky placerait donc presque tous les messages sur une seule partition, consommée par un seul thread — masquant précisément l'anomalie de concurrence que le sandbox veut montrer. Le code calcule donc lui-même la partition (`partitionIndex++ % partitionCount`) lorsque l'option `key` est désactivée. Voir [Architecture et conception des topics](./architecture_et_conception_des_topics.md#comment-ce-projet-lapplique).

## Groupes de consommateurs et rééquilibrage

### KIP-62, KIP-345, KIP-429, KIP-735 — briques du protocole classic

Ces KIP ont façonné le protocole de groupe **classic** que décrit la majorité de la littérature :

- **KIP-62** (0.10.1) a déplacé les heartbeats vers un thread d'arrière-plan et introduit `max.poll.interval.ms` : un thread de traitement qui cesse d'appeler `poll()` est évincé même si les heartbeats continuent. Cela s'applique toujours avec KIP-848, et c'est pourquoi le projet borne `max.poll.records` à 10.
- **KIP-345** (2.3) a ajouté la **static membership** (`group.instance.id`) : un membre qui redémarre avec le même identifiant dans le délai de session récupère ses partitions sans rééquilibrage. Toujours supportée par KIP-848; recommandée pour les pods EKS (p. ex. ordinal de StatefulSet).
- **KIP-429** (2.4) a ajouté le **rééquilibrage coopératif incrémental** (`CooperativeStickyAssignor`) : seules les partitions qui changent de propriétaire sont révoquées. Protocole classic seulement.
- **KIP-735** (3.0) a porté la valeur par défaut de `session.timeout.ms` de 10 s à 45 s. Protocole classic seulement (avec KIP-848, le délai de session est un réglage broker/groupe).

### KIP-848 — Protocole de rééquilibrage nouvelle génération

**Ce qu'il change.** KIP-848 déplace la coordination du groupe vers le broker :

- les membres envoient leur abonnement dans un `ConsumerGroupHeartbeat`; le **coordinateur de groupe calcule l'affectation cible** avec un assignor côté serveur (`uniform` par défaut, ou `range`; `group.consumer.assignors` côté broker, `group.remote.assignor` côté client);
- chaque membre est **réconcilié indépendamment** et de façon incrémentale : une partition est révoquée de son propriétaire avant d'être affectée à un autre, et les membres non concernés continuent de consommer — aucune barrière de synchronisation globale, aucun « stop-the-world »;
- le délai de session et l'intervalle de heartbeat deviennent des **configurations broker/groupe** (`group.consumer.session.timeout.ms`, `group.consumer.heartbeat.interval.ms`);
- les réglages client `partition.assignment.strategy`, `session.timeout.ms`, `heartbeat.interval.ms` et `KafkaConsumer.enforceRebalance()` **ne sont pas utilisables** : ils échouent avec une `ConfigException` lorsque `group.protocol=consumer`;
- `max.poll.interval.ms` et la static membership (`group.instance.id`) demeurent.

KIP-848 est **GA depuis Kafka 4.0** (accès anticipé en 3.7). Le broker l'active par défaut; côté client, il est **opt-in** avec `group.protocol=consumer` (le défaut client reste `classic` dans Kafka 4.x).

**Dans ce projet.** [`ConfigProvider.buildConsumerConfig`](../../src/main/java/org/rd/fullstack/springbooteda/util/kafka/ConfigProvider.java) le fixe pour chaque consommateur classique construit par le sandbox — la `consumerFactory` derrière le `@KafkaListener`, les listeners programmatiques et les consommateurs jetables :

```java
// Activation of the KIP-848 rebalancing protocol (replaces "classic")
props.put(ConsumerConfig.GROUP_PROTOCOL_CONFIG, "consumer");
```

Aucun des réglages classic interdits n'est fixé par le sandbox. Deux consommateurs sont **hors** KIP-848 : la `KafkaSource` Flink, qui affecte elle-même les partitions et ne rejoint jamais le groupe, et le lecteur de DLT de la conciliation, qui utilise `assign()` sans identifiant de groupe. Spring for Apache Kafka supporte KIP-848 depuis la version 4.0.

**À surveiller.** N'ajoutez pas de propriétés propres au classic dans les `extraConsumerProps` d'un topic (le consommateur échouerait à sa création). Les outils de lag fonctionnent sans changement (les offsets validés sont toujours stockés dans `__consumer_offsets`). Voir [Cycle de vie et opérations](./cycle_vie_et_operations.md#le-protocole-consumer-de-kip-848-utilisé-par-ce-projet).

### KIP-1237 et KIP-1274 — vers la fin du protocole classic

- **KIP-1237** (Kafka 4.3) déprécie le réglage broker `group.coordinator.rebalance.protocols`, puisque le broker active désormais toujours les protocoles classic, consumer et share. Les propriétés du broker embarqué dans `EmbeddedBrokerLifecycle` gardent cette entrée en commentaire, marquée *Obsolete* — ce qui est cohérent avec ce KIP.
- **KIP-1274** (première phase dans Kafka 4.3) amorce la dépréciation du protocole classic dans `KafkaConsumer` : les consommateurs qui l'utilisent encore journalisent un message recommandant `group.protocol=consumer`, et les configurations client du classic sont appelées à être dépréciées. Les projets qui, comme celui-ci, utilisent déjà KIP-848 ne sont pas touchés.

## Share groups (files d'attente pour Kafka)

### KIP-932 — Files d'attente pour Kafka (share groups)

**Ce qu'il change.** Un **share group** permet à plusieurs consommateurs de lire les *mêmes* partitions de façon coopérative. Le broker distribue des messages (et non des partitions), chacun avec un **verrou d'acquisition** (`group.share.record.lock.duration.ms`, 30 s par défaut) et un **compteur de livraisons** (`group.share.delivery.count.limit`, 5 par défaut). Le consommateur acquitte chaque message :

| Acquittement | Effet |
| --- | --- |
| `ACCEPT` | Traité; jamais relivré. |
| `RELEASE` | Rendu; relivré (compteur de livraisons incrémenté). |
| `REJECT` | Intraitable; archivé, jamais relivré. |
| `RENEW` | Prolonge le verrou d'acquisition (KIP-1222, voir plus bas). |

Lorsque la limite du compteur de livraisons est atteinte, le message est archivé. La progression est conservée par le coordinateur share dans le topic interne `__share_group_state` (et non sous forme d'offsets validés). L'ordre n'est pas garanti et la livraison est **at-least-once**. L'endroit où un share group commence à lire est une **configuration de groupe**, `share.auto.offset.reset` (`latest` par défaut), définie par l'API Admin — et non une propriété du consommateur.

Maturité : accès anticipé dans Kafka 4.0, préversion en 4.1, **prêt pour la production dans Kafka 4.2**. Sur les grappes de moins de 3 brokers, `share.coordinator.state.topic.replication.factor` et `share.coordinator.state.topic.min.isr` doivent être fixés à 1 avant d'utiliser les share groups.

**Dans ce projet.** La comparaison conceptuelle se trouve dans [Approche classique vs Share Groups](./kafka_classique_share.md). Dans le code :

- [`ConfigProvider.buildShareConsumerConfig`](../../src/main/java/org/rd/fullstack/springbooteda/util/kafka/ConfigProvider.java) fixe `share.acknowledgement.mode=explicit` (chaque message doit être acquitté) et `share.acquire.mode=record_limit` (KIP-1206);
- [`config/KafkaConfig`](../../src/main/java/org/rd/fullstack/springbooteda/config/KafkaConfig.java) déclare une `shareConsumerFactory` et une `shareKafkaListenerContainerFactory` (`ShareAckMode.MANUAL`); tout `@KafkaListener(containerFactory = "shareKafkaListenerContainerFactory")` reçoit donc un `ShareAcknowledgment`;
- [`KafkaSandbox`](../../src/main/java/org/rd/fullstack/springbooteda/util/kafka/KafkaSandbox.java) offre `setupShareMessageListener(...)` (conteneurs share programmatiques), `configureShareGroupOffsetReset(groupId)` (fixe `share.auto.offset.reset=earliest` avec `incrementalAlterConfigs`) et un `ShareConsumerRecordRecoverer` : sur exception du listener, le message est copié dans la DLT de son topic source puis `REJECT`, ou `RELEASE` si la publication DLT échoue;
- le broker embarqué fixe à 1 le facteur de réplication et l'ISR minimal du coordinateur share;
- les share consumers sont exercés par `T2100_KafkaAuto_UT_Tests` (par annotations) et `T2200_KafkaManuel_UT_Tests` (programmatique, avec les cas `ACCEPT`/`RELEASE`/`REJECT`/`RENEW`). **Le pipeline métier lui-même utilise un groupe de consommateurs classique** (`APP-Topic-Group`), car l'ordre par produit importe lorsque l'option `key` est activée.

```java
// Share consumer par annotation (voir KafkaTestListeners dans les tests).
@KafkaListener(topics = "...", groupId = "...", containerFactory = "shareKafkaListenerContainerFactory")
public void listen(ConsumerRecord<String, String> record, ShareAcknowledgment ack) {
    process(record.value());
    ack.acknowledge();            // ACCEPT (sinon ack.release() / ack.reject())
}
```

### KIP-1206 — Limite stricte de messages pour les share consumers

Avant Kafka 4.2, une lecture share pouvait renvoyer plus de messages que `max.poll.records`, car les messages sont acquis par lots. KIP-1206 ajoute le réglage consommateur `share.acquire.mode` : `batch_optimized` (défaut) ou **`record_limit`**, qui fait de `max.poll.records` une limite stricte. Le projet utilise `record_limit` avec `max.poll.records=10`, ce qui borne le travail détenu sous verrou d'acquisition par un même consommateur.

### KIP-1222 — Renouvellement du verrou d'acquisition (`RENEW`)

Kafka 4.2 ajoute le type d'acquittement `RENEW` (mode explicite seulement) : un consommateur dont le traitement risque de dépasser la durée du verrou d'acquisition peut prolonger ce verrou sans changer l'état du message, au lieu de perdre le message au profit d'un autre consommateur et de le traiter deux fois. Spring for Apache Kafka 4.1 l'expose sous la forme `ShareAcknowledgment.renew()`. `RENEW` n'est pas un acquittement final : le message doit ensuite être accepté, rendu ou rejeté. **Exercé dans `T2200_KafkaManuel_UT_Tests`** (un message `RENEW:` est seulement renouvelé, il est donc relivré plus tard); non utilisé par le pipeline métier, qui fonctionne sur un groupe de consommateurs classique.

### KIP-1191 — Files de lettres mortes pour les share groups

Kafka 4.4 ajoute des DLQ côté broker pour les share groups (exige la fonctionnalité `share.version` au niveau 2). Les messages qui atteignent la limite du compteur de livraisons, ou qui sont rejetés, sont écrits par le broker dans le topic désigné par la **configuration de groupe** `errors.deadletterqueue.topic.name`. Garde-fous côté broker : le nom du topic doit commencer par `errors.deadletterqueue.topic.name.prefix` (`dlq.` par défaut), le topic doit avoir `errors.deadletterqueue.group.enable=true`, la création automatique est contrôlée par `errors.deadletterqueue.auto.create.topics.enable`, et la copie des données du message d'origine est optionnelle (`errors.deadletterqueue.copy.record.enable`). Les messages de DLQ portent des en-têtes de contexte `__dlq.errors.*`.

**Dans ce projet**, la DLT share est gérée **côté client** par le `ShareConsumerRecordRecoverer` (copie + `REJECT`), qui fonctionne sur tout broker Kafka ≥ 4.2, mais seulement pour les exceptions du listener — pas pour les messages archivés après trop de `RELEASE` ou d'expirations de verrou. Passer à KIP-1191 couvrirait aussi ces cas, au prix d'une convention de nommage (préfixe `dlq.` par défaut) différente du suffixe `-dlt` du projet.

### KIP-1240 et KIP-1323 — Administration des share groups

KIP-1240 (Kafka 4.3) ajoute de nouvelles configurations broker et groupe pour contrôler le comportement des share groups, et KIP-1323 (Kafka 4.4) permet à `kafka-share-groups.sh` d'initialiser les offsets d'un share group à partir d'un fichier (par exemple à partir des offsets validés d'un groupe de consommateurs, pour migrer un consumer group vers un share group). Le `configureShareGroupOffsetReset(...)` du sandbox attend 2 s après la modification de configuration parce que le broker embarqué la confirme avant que le coordinateur share ne l'applique; revalidez ce contournement lors des mises à niveau.

## API Admin utilisées par le sandbox

### KIP-107, KIP-339, KIP-396, KIP-709 — API Admin

| KIP | API | Kafka | Utilisée par |
| --- | --- | --- | --- |
| KIP-107 | `Admin.deleteRecords(...)` | 0.11 | `KafkaSandbox.flushTopic` / `flushDLTForTopic` — purge les DLT avant une exécution hors rejeu |
| KIP-339 | `Admin.incrementalAlterConfigs(...)` | 2.3 | `KafkaSandbox.configureShareGroupOffsetReset` (type de ressource `GROUP`) |
| KIP-396 | `Admin.alterConsumerGroupOffsets(...)`, `Admin.listOffsets(...)` | 2.5 | `KafkaSandbox.seekConsumerGroupOffsets`, offsets de fin de log pour le lag |
| KIP-709 | `Admin.listConsumerGroupOffsets(Map<String, ListConsumerGroupOffsetsSpec>)` (plusieurs groupes en une requête) | 3.3 | `calculateConsumerGroupsLag`, `ConsumerGroupMonitor.checkGroups` |

`alterConsumerGroupOffsets` est refusé par le broker tant que le groupe a des membres actifs : c'est une propriété de l'API, et non une limite du sandbox.

## Observabilité

### KIP-714 — Métriques et observabilité des clients

KIP-714 (Kafka 3.7) permet au broker de demander des métriques aux clients (producteur, consommateur, admin) au moyen des API `GetTelemetrySubscriptions` / `PushTelemetry`; les opérateurs choisissent quelles métriques et quels clients avec `kafka-client-metrics.sh`, et un plugin `ClientTelemetry` côté broker les exporte. Cela donne une vue côté grappe de la santé des clients sans instrumenter chaque application. Les clients 3.7+ le supportent (`enable.metrics.push`, `true` par défaut); le broker a besoin d'un reporter de métriques qui implémente le plugin de télémétrie. **Non configuré dans ce projet**, qui expose la santé de Kafka par son propre tableau de bord; voir [Gouvernance et observabilité](./gouvernance_et_observabilite.md#métriques-kafka).

## KIP de Kafka Streams (pertinents, non utilisés)

Le projet n'utilise pas Kafka Streams, mais deux KIP récents modifient la comparaison faite dans [Sémantiques de livraison et fiabilité](./semantiques_livraison_et_fiabilite.md#sémantique-exactly-once-de-kafka-streams) :

- **KIP-1071** — le protocole de rééquilibrage de Streams, bâti sur KIP-848 (affectation des tâches côté broker; accès anticipé en 4.1, GA en 4.2).
- **KIP-1034** — DLQ natives pour les gestionnaires d'exceptions de Kafka Streams (Kafka 4.2); Spring for Apache Kafka 4.1 fournit les gestionnaires correspondants.

## Comment ce projet l'applique

```mermaid
flowchart LR
    subgraph Producteur
        P["PipelineSrv.publish()<br/>transactionnel (KIP-98, KIP-890)<br/>acks=all, idempotent (KIP-679)<br/>partition explicite (KIP-480/794)"]
    end
    P --> T[("APP-Kafka-Requests / APP-Flink-requests<br/>broker KRaft (KIP-500)")]
    T -->|"read_committed<br/>group.protocol=consumer (KIP-848)"| L["@KafkaListener<br/>APP-Topic-Group"]
    T -->|"KafkaSource Flink<br/>(sans appartenance au groupe)"| F["Job Flink"]
    T -.->|"share consumers (KIP-932, KIP-1206)<br/>tests T2100/T2200"| S["Listeners share"]
    A["Admin KafkaSandbox<br/>KIP-107, 339, 396, 709, 1043"] -.-> T
```

| Préoccupation | Réglage / API | KIP | Code |
| --- | --- | --- | --- |
| Publication atomique d'un lot | `executeInTransaction`, `transactional.id` | 98, 890 | `PipelineSrv`, `ConfigProvider` |
| Producteur durable | `acks=all`, idempotence par défaut | 679 | `ConfigProvider.buildProducerConfig` |
| Masquer les messages annulés | `isolation.level=read_committed` | 98 | `ConfigProvider.buildConsumerConfig`, `FlinkSrv` |
| Répartition sans clé | numéro de partition explicite | 480, 794 | `PipelineSrv.publish` |
| Protocole de rééquilibrage | `group.protocol=consumer` | 848 | `ConfigProvider.buildConsumerConfig` |
| Lecture bornée | `max.poll.records=10` | 62 | `KafkaConstants.CST_MAX_POLL_RECORDS` |
| Share consumers | `share.acknowledgement.mode=explicit`, `share.acquire.mode=record_limit` | 932, 1206 | `ConfigProvider.buildShareConsumerConfig` |
| Position de départ share | config de groupe `share.auto.offset.reset=earliest` | 932, 339 | `KafkaSandbox.configureShareGroupOffsetReset` |
| Share groups sur un seul broker | RF/ISR minimal du coordinateur share = 1 | 932 | `EmbeddedBrokerLifecycle` |
| Lag des groupes | `listGroups`, offsets groupés | 1043, 709, 396 | `KafkaSandbox`, `ConsumerGroupMonitor` |
| Purge des DLT | `deleteRecords` | 107 | `KafkaSandbox.flushTopic` |

## Écarts et recommandations

Ces points ont été relevés en confrontant le code aux KIP ci-dessus. Aucun ne bloque le sandbox; ils comptent lors d'une évolution vers la production.

1. **`transactional.id` stable (KIP-98/KIP-447).** L'identifiant aléatoire empêche l'exclusion des zombies entre redémarrages. En production, dérivez-le d'une identité stable (nom du service + ordinal du pod) ou utilisez le `transactionIdPrefix` de Spring.
2. **`unstable.api.versions.enable=true` sur le broker embarqué.** Nécessaire pour les share groups avant Kafka 4.2 seulement; avec Kafka 4.4, il peut être retiré afin que les tests ne dépendent pas d'API instables.
3. **Lag des share groups.** Le tableau de bord exclut les share groups. Kafka 4.2 a ajouté le lag des share groups; l'exposer (p. ex. avec `Admin.listShareGroupOffsets`) rendrait les share consumers observables et utilisables par un autoscaling fondé sur le lag.
4. **DLQ share (KIP-1191).** Le recoverer côté client n'attrape pas les messages archivés après la limite du compteur de livraisons. Sur un broker 4.4 avec `share.version=2`, envisagez la DLQ côté broker (attention à la règle du préfixe `dlq.`).
5. **Traitements share longs (KIP-1222).** Les tests montrent déjà `ShareAcknowledgment.renew()`; tout vrai listener share avec des appels aval lents devrait l'utiliser pour éviter l'expiration du verrou et le double traitement.
6. **Image middleware à un seul nœud.** `Dockerfile.eda-middleware` n'abaisse pas `share.coordinator.state.topic.replication.factor` / `min.isr` à 1; les share groups ne peuvent pas être utilisés tels quels contre cette image. Elle exécute Kafka 4.3.1 alors que les clients sont en 4.4 (compatible, mais KIP-1191 et KIP-1323 exigent un broker 4.4).
7. **Hygiène KIP-848.** Gardez les réglages propres au classic hors des `extraConsumerProps`, du YAML et des exemples; le YAML illustratif du guide de cycle de vie est étiqueté en conséquence.

## Sources et lectures complémentaires

- [Apache Kafka — Consumer Rebalance Protocol (KIP-848)](https://kafka.apache.org/44/operations/consumer-rebalance-protocol/)
- [Apache Kafka — Transaction Protocol (KIP-890)](https://kafka.apache.org/44/operations/transaction-protocol/)
- [Apache Kafka — Group configs (share groups, KIP-1191)](https://kafka.apache.org/44/configuration/group-configs/)
- [Annonce de la version Apache Kafka 4.0.0](https://kafka.apache.org/blog/2025/03/18/apache-kafka-4.0.0-release-announcement/)
- [Annonce de la version Apache Kafka 4.2.0](https://kafka.apache.org/blog/2026/02/17/apache-kafka-4.2.0-release-announcement/)
- [Annonce de la version Apache Kafka 4.4.0](https://kafka.apache.org/blog/2026/10/22/apache-kafka-4.4.0-release-announcement/)
- [Notes de mise à niveau Apache Kafka 4.2 (share groups sur moins de 3 brokers)](https://kafka.incubator.apache.org/42/getting-started/upgrade/)
- Pages KIP : [KIP-848](https://cwiki.apache.org/confluence/spaces/KAFKA/pages/217387038/KIP-848+The+Next+Generation+of+the+Consumer+Rebalance+Protocol), [KIP-1043](https://cwiki.apache.org/confluence/display/KAFKA/KIP-1043:+Administration+of+groups), [KIP-1191](https://cwiki.apache.org/confluence/display/KAFKA/KIP-1191%3A+Dead-letter+queues+for+share+groups), [KIP-1222](https://cwiki.apache.org/confluence/display/KAFKA/KIP-1222:+Acquisition+lock+timeout+renewal+in+share+consumer+explicit+mode), [KIP-1274](https://cwiki.apache.org/confluence/display/KAFKA/KIP-1274:+Deprecate+and+remove+support+for+Classic+rebalance+protocol+in+KafkaConsumer), [KIP-890](https://cwiki.apache.org/confluence/display/KAFKA/KIP-890:+Transactions+Server-Side+Defense)
- [Spring for Apache Kafka — Kafka Queues (share consumer)](https://docs.spring.io/spring-kafka/reference/4.1-SNAPSHOT/kafka/kafka-queues.html), [version Spring for Apache Kafka 4.2.0](https://spring.io/blog/2026/11/19/spring-kafka-4)
- Guides associés : [Approche classique vs Share Groups](./kafka_classique_share.md), [Cycle de vie et opérations](./cycle_vie_et_operations.md), [Sémantiques de livraison et fiabilité](./semantiques_livraison_et_fiabilite.md), [Guides du sandbox](./guides_sandbox.md)
