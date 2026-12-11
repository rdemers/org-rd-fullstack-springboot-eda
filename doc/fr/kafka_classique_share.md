
# Approche classique vs. Share Groups

> Fait partie du **Kafka Engineering Guide** de `org-rd-fullstack-springboot-eda`. Voir le [LISEZ_MOI du projet](./LISEZ_MOI.md).

**Portée :** Apache Kafka propose deux modèles de consommation qui répondent à des besoins différents : le **Consumer Group classique** et le **Share Group**, introduit avec le protocole de consommation partagée (KIP-932).

## Table des matières

- [Consommateur](#consommateur)
- [Approche classique : Consumer Group](#approche-classique--consumer-group)
- [Nouvelle approche : Share Group (KIP-932)](#nouvelle-approche--share-group-kip-932)
- [Tableau comparatif](#tableau-comparatif)
- [Impacts sur l&#39;architecture EDA](#impacts-sur-larchitecture-eda)
- [Comment ce projet l'applique](#comment-ce-projet-lapplique)
- [Synthèse architecturale](#synthèse-architecturale)

## **Consommateur**

La différence fondamentale concerne la manière dont Kafka distribue les messages et gère leur traitement.

- **Consumer Group classique :** les partitions sont attribuées aux consommateurs. Chaque partition est consommée par un seul consommateur du groupe à la fois.
- **Share Group :** les messages peuvent être distribués entre plusieurs consommateurs du même groupe, même lorsqu'ils appartiennent à une seule partition.

## Approche classique : Consumer Group

Une partition est attribuée à un seul consommateur à la fois au sein du groupe. Le Consumer Group classique privilégie la lecture séquentielle des partitions, avec une gestion de la progression basée sur les offsets.

**Caractéristiques :**

- Un seul consommateur actif par partition et par groupe.
- Le parallélisme est limité par le nombre de partitions.
- L'ordre des messages est préservé au niveau de la lecture d'une partition.
- La progression est suivie à l'aide des offsets validés.
- Un rééquilibrage peut être nécessaire lorsque la répartition des consommateurs change. Depuis Kafka 4.0, le protocole consumer de **KIP-848** (`group.protocol=consumer`, utilisé par ce projet) le rend coordonné par le broker et incrémental; le protocole historique **classic** reste le défaut côté client.

Ce modèle convient particulièrement aux traitements qui exigent un ordre de lecture prévisible, aux projections d'états métier et aux applications de traitement de flux.

## Nouvelle approche : Share Group (KIP-932)

Plusieurs consommateurs peuvent traiter des messages provenant de la même partition. Le Share Group privilégie la distribution du travail et le parallélisme, avec un suivi individuel des messages.

**Caractéristiques :**

- Plusieurs consommateurs peuvent partager une même partition.
- Le parallélisme n'est plus limité par le nombre de partitions.
- L'ordre global de traitement des messages n'est plus garanti, même à l'intérieur d'une partition.
- Chaque message possède son propre état de traitement.
- Les échecs peuvent entraîner une redistribution individuelle des messages.
- Kafka comptabilise les tentatives de livraison afin de limiter les reprises infinies (`group.share.delivery.count.limit`, 5 par défaut); chaque message acquis est protégé par un verrou d'acquisition (`group.share.record.lock.duration.ms`, 30 s par défaut).
- Chaque message est acquitté individuellement : `ACCEPT`, `RELEASE` (relivrer), `REJECT` (archiver) et, depuis Kafka 4.2, `RENEW` pour prolonger le verrou (KIP-1222).
- La position de départ est une **configuration de groupe** (`share.auto.offset.reset`, `latest` par défaut) définie par l'API Admin, et non une propriété du consommateur.

Cette approche rapproche Kafka d'un modèle de file de travaux, sans transformer ses topics en files de messages traditionnelles.

## Tableau comparatif

| Critère                   | Consumer Group                            | Share Group                                  |
| -------------------------- | ----------------------------------------- | -------------------------------------------- |
| Unité de distribution     | Partition                                 | Messages / lots                              |
| Affectation des partitions | Exclusive                                 | Partagée                                    |
| Parallélisme              | Limité par les partitions                | Indépendant du nombre de partitions         |
| Ordre de lecture           | Garanti par partition                     | Non garanti entre les lots                   |
| Suivi de la progression    | Validation des offsets                    | Acquittement individuel                      |
| Gestion des échecs        | Relecture depuis les offsets non validés | Relivraison des messages non acquittés      |
| Messages problématiques   | Gestion au niveau de l'application (DLT)  | Compteur de tentatives et archivage; DLQ côté broker depuis Kafka 4.4 (KIP-1191) |
| Rééquilibrage             | KIP-848 (ou classic)                      | Aucune affectation de partitions à rééquilibrer |
| Stockage de la progression | `__consumer_offsets`                     | `__share_group_state`                        |
| Cas d'utilisation          | Flux ordonnés, états métier            | Travaux indépendants, traitement parallèle |

## Impacts sur l'architecture EDA

Le choix entre les deux modèles devrait principalement dépendre de la sémantique métier des événements.

**Consumer Group classique :** à privilégier lorsque les événements représentent une succession de changements d'état dont l'ordre est important.

Exemple : création d'une commande, paiement, expédition et annulation.

**Share Group :** à privilégier lorsque les messages représentent des travaux indépendants pouvant être exécutés dans n'importe quel ordre.

Exemple : génération de documents, envoi de notifications ou traitement parallèle de fichiers.

Un point important : **le Share Group ne supprime pas le besoin d'idempotence**. La livraison reste de type *at-least-once*. Une panne après le commit métier, mais avant l'acquittement Kafka, peut entraîner une nouvelle livraison du message.

## Comment ce projet l'applique

- **Le pipeline métier utilise un consumer group** (`APP-Topic-Group`, protocole KIP-848) : avec l'option `key` activée, l'ordre par produit fait partie de l'invariant d'inventaire, ce qu'un share group ne peut pas garantir.
- **Les share groups sont câblés et testés.** [`config/KafkaConfig`](../../src/main/java/org/rd/fullstack/springbooteda/config/KafkaConfig.java) déclare une `shareKafkaListenerContainerFactory` (`ShareAckMode.MANUAL`) et [`KafkaSandbox`](../../src/main/java/org/rd/fullstack/springbooteda/util/kafka/KafkaSandbox.java) fournit `setupShareMessageListener(...)` et `configureShareGroupOffsetReset(...)`. Les share consumers utilisent `share.acknowledgement.mode=explicit` et `share.acquire.mode=record_limit` (KIP-1206, de sorte que `max.poll.records=10` est une limite stricte). Les tests `T2100_KafkaAuto_UT_Tests` et `T2200_KafkaManuel_UT_Tests` exercent `ACCEPT`, `RELEASE`, `REJECT` et `RENEW`.
- **DLT des share groups.** Les share groups n'ont pas de DLT avant Kafka 4.4. Le `ShareConsumerRecordRecoverer` du projet copie dans la DLT de son topic un message dont le listener a levé une exception, puis le `REJECT` (`RELEASE` si la copie échoue).
- **Un seul broker.** Le broker embarqué fixe `share.coordinator.state.topic.replication.factor` et `share.coordinator.state.topic.min.isr` à 1, ce que Kafka exige pour les share groups sur les grappes de moins de 3 brokers.

Détails, versions et recommandations : [KIP Kafka utilisés par ce projet](./kip_kafka.md#kip-932--files-dattente-pour-kafka-share-groups).

## Synthèse architecturale

> Le **Consumer Group classique** privilégie la cohérence et l'ordre des flux d'événements, avec un parallélisme déterminé par les partitions.
>
> Le **Share Group** privilégie la distribution dynamique des traitements, avec un parallélisme indépendant des partitions, au prix d'une perte de garantie sur l'ordre de traitement.
>
> Les deux modèles sont complémentaires : le premier convient davantage au traitement des événements métier ordonnés, tandis que le second répond aux besoins de traitement concurrent de travaux indépendants.

**Point de vigilance :** les Share Groups sont apparus en accès anticipé dans Kafka 4.0, puis en préversion dans Kafka 4.1, et sont **prêts pour la production depuis Kafka 4.2** (ce projet utilise les clients Kafka 4.4 par Spring Boot 4.2). Avant une adoption en production, il faut vérifier la version du broker (≥ 4.2), la prise en charge de la fonctionnalité par la plateforme Kafka gérée utilisée, et si vos outils (suivi du lag, autoscaling) comprennent les share groups.
