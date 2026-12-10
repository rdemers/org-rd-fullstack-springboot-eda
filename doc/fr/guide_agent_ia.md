# Guide de l'agent IA

> Partie de la documentation du projet `org-rd-fullstack-springboot-eda`. Voir le [LISEZ_MOI du projet](./LISEZ_MOI.md).

**Portée :** utilisation de la configuration d'agent IA du dépôt avec Codex, Claude Code et les autres assistants de développement qui prennent en charge les instructions de dépôt et les Agent Skills.

Cette configuration aide une IA à comprendre l'architecture Spring Boot, Nuxt et événementielle du projet avant de créer ou de modifier du code.

## Table des matières

- [Vue d'ensemble](#vue-densemble)
- [Notions de base sur l'IA](#notions-de-base-sur-lia)
- [Première configuration](#première-configuration)
- [Boucle de collaboration](#boucle-de-collaboration)
- [Modèles de prompts](#modèles-de-prompts)
- [Comprendre une réponse de l'IA](#comprendre-une-réponse-de-lia)
- [Workflow d'équipe](#workflow-déquipe)
- [Erreurs fréquentes des débutants](#erreurs-fréquentes-des-débutants)
- [Surfaces IA](#surfaces-ia)
- [Fichiers du dépôt et responsabilités](#fichiers-du-dépôt-et-responsabilités)
- [Catalogue des skills](#catalogue-des-skills)
- [Rédiger une demande efficace](#rédiger-une-demande-efficace)
- [Flux de travail standard](#flux-de-travail-standard)
- [Dériver une nouvelle application](#dériver-une-nouvelle-application)
- [Tests](#tests)
- [Sécurité et limites opérationnelles](#sécurité-et-limites-opérationnelles)
- [Dépannage](#dépannage)
- [Maintenir la configuration IA](#maintenir-la-configuration-ia)
- [Premier prompt recommandé](#premier-prompt-recommandé)

## Vue d'ensemble

Le dépôt contient quatre niveaux de directives IA :

```text
AGENTS.md
    Règles partagées du dépôt et définition de terminé

CLAUDE.md
    Point d'entrée Claude Code qui importe AGENTS.md

.agents/skills/<skill>/SKILL.md
    Flux de travail réutilisables sélectionnés selon la demande

.agents/references/
    Exemples techniques détaillés et références propres au projet
```

Le code de l'application reste la source de vérité pour les détails d'implémentation. Les fichiers IA expliquent comment l'inspecter, quels modèles réutiliser et comment vérifier une modification.

## Notions de base sur l'IA

Un assistant de développement IA n'est pas seulement une fenêtre de conversation. Dans ce dépôt, il faut le voir comme un modèle qui fonctionne avec un contexte contrôlé :

```text
Modèle
  + instructions du dépôt
  + skill sélectionné
  + code source et références pertinentes
  + outils disponibles
  + permissions et limites d'autorisation de l'utilisateur
  = session d'agent
```

Les principaux termes sont les suivants :

| Terme | Signification dans ce dépôt |
|---|---|
| Modèle | Modèle de langage qui lit le contexte, raisonne et produit du texte ou du code. |
| Agent | Modèle qui fonctionne avec des instructions, le contexte du dépôt et des outils pour réaliser une tâche. |
| Prompt | Demande de l'utilisateur et contraintes immédiates de la tâche courante. |
| `AGENTS.md` | Règles durables du dépôt qui s'appliquent largement au travail de développement. |
| `CLAUDE.md` | Point d'entrée Claude Code qui importe les règles partagées du dépôt. |
| Skill | Workflow ciblé et réutilisable sélectionné lorsqu'une demande correspond à sa description. |
| Référence | Connaissance détaillée du projet chargée seulement lorsque le skill la demande. |
| Outil | Capacité de lire des fichiers, modifier des fichiers, exécuter une commande ou utiliser un connecteur. |
| MCP | Modèle de protocole et de serveur pour exposer à un agent des outils ou des données externes contrôlés. |
| Contexte | Instructions, fichiers, sorties de commandes et éléments de conversation visibles par le modèle. |
| Vérification | Éléments observables provenant de tests, constructions, inspections ou autres contrôles. |

Une IA n'apprend pas durablement le projet à partir d'une seule conversation. Ce sont les fichiers du dépôt qui rendent la connaissance du projet répétable pour l'équipe.

Tous les fichiers Markdown ne sont pas chargés automatiquement :

- `AGENTS.md` et `CLAUDE.md` sont les fichiers d'entrée des outils correspondants;
- le nom et la description d'un skill aident l'IA à décider si elle doit le charger;
- le fichier `SKILL.md` complet est chargé lorsque le skill s'applique;
- les références sont chargées seulement lorsque le skill demande de les consulter;
- `README.md` et les fichiers sous `doc/` sont des documents que l'IA peut inspecter lorsqu'ils sont pertinents.

Ce chargement progressif permet de garder les tâches courantes ciblées et évite d'envoyer tout le manuel du dépôt à chaque demande.

## Première configuration

Un débutant peut suivre cette séquence après un nouveau clonage.

### 1. Confirmer le dépôt et les outils

Ouvrir un terminal à la racine du dépôt et vérifier l'état de travail :

```text
git status --short
rg --files -g 'AGENTS.md' -g 'CLAUDE.md' -g 'SKILL.md'
```

Lire les fichiers dans cet ordre :

1. `README.md` pour savoir comment exécuter l'application;
2. `AGENTS.md` pour connaître les règles que l'IA doit suivre;
3. `.agents/project-context.md` pour la carte du projet;
4. ce guide pour le workflow IA;
5. le skill sélectionné et ses références pour la tâche précise.

Ne pas commencer par demander à l'IA de modifier le code. Vérifier d'abord qu'elle trouve bien les instructions du dépôt.

### 2. Préparer Claude Code au besoin

Avec Claude Code, exécuter le script décrit dans [Surfaces IA](#surfaces-ia). Les skills canoniques restent sous `.agents/skills`; `.claude/skills` est seulement un lien d'accès local.

Si le script signale un problème de permissions, utiliser la junction de secours sous Windows ou la commande de lien symbolique sur Unix. Ne pas copier et modifier indépendamment chaque skill sous `.claude/skills`.

### 3. Commencer par un prompt d'orientation en lecture seule

Utiliser ce prompt avant d'autoriser l'implémentation :

```text
Lis AGENTS.md, .agents/project-context.md et doc/fr/guide_agent_ia.md.
Ne modifie aucun fichier. Résume l'architecture, liste les skills pertinents
pour ma demande, identifie l'implémentation existante la plus proche et propose
les commandes de vérification que tu exécuterais.
```

Le résultat attendu est une explication et un plan, pas un diff de code.

### 4. Vérifier la portée proposée

Avant l'implémentation, s'assurer que l'IA comprend si la demande concerne :

- une modification de l'application actuelle;
- un nouveau module;
- une nouvelle application dérivée du template;
- une modification de documentation ou de configuration.

Cette distinction évite une erreur fréquente des débutants : demander une « nouvelle application » et recevoir une fonctionnalité ajoutée à l'application courante, ou demander une fonctionnalité et recevoir un projet inutilement nouveau.

## Boucle de collaboration

Utiliser une boucle de collaboration par étapes pour toute tâche plus grande qu'une modification d'une ligne :

```text
Expliquer → Planifier → Autoriser → Implémenter → Vérifier → Réviser
```

### Expliquer

Demander à l'IA de décrire ce qu'elle a trouvé et quels modèles du dépôt s'appliquent. C'est utile lorsqu'on apprend encore le projet.

### Planifier

Demander les fichiers visés, les hypothèses, les skills sélectionnés, les risques et les commandes de vérification. Le plan doit être assez précis pour être révisé par un collègue.

### Autoriser

Autoriser l'implémentation seulement lorsque la portée est correcte. L'autorisation d'une fonctionnalité ne donne pas automatiquement le droit d'effectuer des opérations destructrices, de modifier la production, de réinitialiser des offsets ou d'écrire dans un emplacement externe.

### Implémenter

Demander une tranche verticale cohérente. L'IA doit mettre à jour ensemble le backend, le frontend, la configuration, les tests et la documentation applicables, plutôt que de laisser des classes placeholders déconnectées.

### Vérifier

Exiger les commandes exactes et les résultats observés. Une phrase comme « les tests devraient passer » ne constitue pas une preuve qu'ils ont passé.

### Réviser

Inspecter le diff, particulièrement la sécurité, la cohérence des données, les fichiers générés, les noms de topics, la gestion des erreurs et les tests. Demander à l'IA d'expliquer tout fichier inconnu.

Pour une petite modification, la boucle peut être condensée dans un seul prompt. Pour une nouvelle application ou une fonctionnalité transversale, conserver les étapes séparées.

## Modèles de prompts

Les modèles suivants aident les débutants à contrôler le niveau d'autonomie.

### Comprendre seulement

```text
Explique comment fonctionne le listener Kafka existant. Lis les fichiers et la
documentation pertinents, mais ne modifie rien. Inclus l'identifiant du listener,
le topic, le groupe de consommateurs, le mode d'acknowledgement, le comportement
retry/DLT et les tests qui le couvrent.
```

### Planifier seulement

```text
Planifie l'ajout d'une fonctionnalité CRUD pour des fournisseurs. Sélectionne le
skill approprié, identifie le modèle Product existant, liste chaque fichier que
tu prévois modifier, énonce les hypothèses et propose les commandes de vérification.
Ne modifie aucun fichier.
```

### Implémenter avec des limites

```text
Implémente le plan approuvé pour la fonctionnalité CRUD des fournisseurs. Reste
dans ce dépôt, n'ajoute pas Kafka, conserve les rôles de sécurité existants,
ajoute la tranche verticale backend et Nuxt, écris le test MVC et exécute les
vérifications ciblées. Rapporte les fichiers modifiés et les résultats observés.
```

### Diagnostiquer sans corriger

```text
Diagnostique pourquoi T8200_ProductController_UT_Tests échoue. Inspecte la sortie
du test et le code pertinent. Explique la cause racine et propose une correction,
mais ne modifie aucun fichier.
```

### Réviser une modification

```text
Révise l'état de travail actuel pour détecter les erreurs et régressions. Compare
le diff à AGENTS.md et vérifie la sécurité, la validation, les règles Kafka
d'acknowledgement/idempotence, le packaging frontend et les tests. Rapporte les
constats avec leur priorité et l'emplacement des fichiers; ne modifie rien.
```

### Demander une application dérivée

```text
Planifie une nouvelle application indépendante dérivée de ce template. Utilise
la destination ../billing, groupId com.example, artifactId billing et package
com.example.billing. Conserve seulement la capacité Web CRUD. Exécute d'abord le
dry-run et arrête-toi avant l'écriture jusqu'à ma confirmation.
```

Un bon prompt précise le résultat attendu, les limites, ce qui ne doit pas arriver et les preuves attendues à la fin.

## Comprendre une réponse de l'IA

Un débutant doit rechercher cinq éléments dans une bonne réponse IA :

| Élément | Question à poser |
|---|---|
| Portée | L'IA dit-elle ce qu'elle a modifié et ce qu'elle n'a volontairement pas modifié? |
| Hypothèses | Les décisions manquantes sont-elles énoncées au lieu d'être cachées? |
| Preuves | Les commandes et les résultats observés sont-ils listés? |
| Risques | La sécurité, la cohérence des données, le déploiement et les limites de production sont-ils mentionnés? |
| Prochaine action | Est-il clair ce qui reste à faire par l'utilisateur ou le réviseur? |

Ces formulations indiquent qu'il faut demander plus d'information :

- « Je suppose que... » — vérifier que l'hypothèse est acceptable;
- « Je n'ai pas pu exécuter... » — comprendre pourquoi et décider si le contrôle est requis;
- « Cela devrait fonctionner... » — demander un résultat de vérification réel;
- « Pour la production... » — identifier les valeurs de démonstration à remplacer;
- « J'ai modifié plusieurs fichiers... » — inspecter le diff complet, pas seulement le résumé.

Une réponse concise n'est pas forcément une réponse complète. Pour une implémentation, le rapport final doit permettre à un autre collègue de reproduire le résultat.

## Workflow d'équipe

Traiter la configuration IA comme du code partagé du projet :

1. travailler sur une branche;
2. conserver `AGENTS.md`, les skills et les références dans le dépôt;
3. ne pas committer le lien local `.claude/skills`;
4. réviser attentivement les changements de descriptions de routage;
5. mettre à jour les scénarios d'évaluation lorsqu'un comportement change;
6. inclure la documentation et les résultats de vérification dans la pull request;
7. demander à un collègue d'essayer un prompt réaliste dans une session neuve.

Lorsqu'un nouveau workflow récurrent apparaît, décider où il doit vivre :

| Besoin | Emplacement recommandé |
|---|---|
| Une seule demande | Le prompt ou la conversation courante |
| Une règle de ce dépôt | `AGENTS.md` |
| Une tâche répétitive avec un objectif reconnaissable | Un fichier `.agents/skills/<name>/SKILL.md` ciblé |
| Un schéma, une politique ou un exemple détaillé | Un fichier `references/` du skill ou `.agents/references/` |
| Une transformation ou vérification déterministe | Un script |
| Des données externes en temps réel ou une action contrôlée | Un outil autorisé ou un serveur MCP |

Ne pas transformer chaque explication utile en skill. Un skill est pertinent lorsque le workflow se répète et que ses instructions changent les décisions de l'IA.

## Erreurs fréquentes des débutants

- Demander l'implémentation avant de préciser si le résultat appartient à ce dépôt ou à une nouvelle application.
- Donner une demande vague en supposant que l'IA connaît les champs métier, les rôles ou le contrat du topic.
- Ajouter Kafka, Flink ou Hazelcast à une fonctionnalité Web simple sans besoin d'asynchronisme ou d'état distribué.
- Considérer le code généré comme correct parce qu'il semble plausible.
- Accepter un résultat PASS sans commande ni sortie observée.
- Modifier directement `.claude/skills` et créer une deuxième copie du skill canonique.
- Oublier les fichiers de traduction frontend ou la sortie `.jamstack` obsolète lors du packaging du JAR.
- Utiliser un offset Kafka comme clé d'idempotence.
- Exposer la réinitialisation des offsets ou la suppression de topics lorsque seule la pause/reprise a été demandée.
- Partager des secrets dans un prompt, un log, une issue ou un commit.
- Demander une refonte générale alors qu'une tranche verticale ciblée suffirait.

En cas de doute, demander à l'IA d'expliquer son plan et ses risques avant de l'autoriser à modifier les fichiers.

## Surfaces IA

### Codex

Codex utilise `AGENTS.md` comme guide du dépôt et découvre les skills locaux sous `.agents/skills/`.

Lorsqu'une demande correspond à la description d'un skill, l'IA peut charger son fichier `SKILL.md` et les références que celui-ci demande de consulter.

Utiliser Codex pour :

- comprendre l'architecture du dépôt;
- implémenter une fonctionnalité backend ou frontend;
- créer des producteurs et consommateurs Kafka;
- ajouter le contrôle des listeners;
- écrire des tests;
- dériver une nouvelle application à partir du template;
- revoir et vérifier une modification.

### Claude Code

Claude Code lit `CLAUDE.md`. Ce fichier importe le `AGENTS.md` partagé; les règles du dépôt ne sont donc pas dupliquées.

Claude Code s'attend à trouver les skills sous `.claude/skills/`. Les copies canoniques sont conservées sous `.agents/skills/`; `.claude/skills` est un lien local créé après le clonage.

Exécuter le script depuis la racine du dépôt :

```powershell
pwsh -File scripts/setup-claude-skills.ps1                               # PowerShell 7
powershell -ExecutionPolicy Bypass -File scripts/setup-claude-skills.ps1 # Windows PowerShell 5.1
```

Le script crée un lien symbolique lorsque les permissions le permettent et utilise sinon une jonction Windows. Il peut être relancé sans risque : un lien existant est remplacé, un vrai répertoire n'est jamais supprimé. Le répertoire `.claude/` est ignoré par Git afin que les skills ne soient pas dupliqués dans le dépôt.

Sur un système de type Unix :

```bash
sh scripts/setup-claude-skills.sh
```

Après avoir créé le lien, démarrer une nouvelle session Claude Code à la racine du dépôt.

## Fichiers du dépôt et responsabilités

### `AGENTS.md`

`AGENTS.md` contient les règles durables du projet. Il définit :

- la portée du projet et son rôle de template;
- les prérequis Java, Maven et Node;
- les emplacements du backend et du frontend;
- la décision entre CRUD simple et capacité métier;
- les règles de fiabilité Kafka et EDA;
- les rôles de sécurité et les hypothèses de base de données;
- les commandes de vérification;
- la définition de terminé;
- les skills disponibles.

L'IA doit lire ce fichier avant de modifier le code. Le fichier doit rester concis et se limiter aux règles applicables à la plupart des tâches.

### `CLAUDE.md`

`CLAUDE.md` est volontairement court. Il dirige Claude Code vers les instructions partagées et explique comment initialiser le lien local vers les skills.

Ne pas maintenir une deuxième copie des règles du dépôt dans `CLAUDE.md`.

### `.agents/project-context.md`

Ce fichier fournit une carte compacte du dépôt :

- répertoires importants;
- modules et couplages;
- bandes de numérotation des tests;
- modèles opérationnels existants;
- références techniques importantes.

L'utiliser pour orienter l'IA avant de lire une grande partie de l'arborescence source.

### `.agents/skills/`

Chaque skill est un répertoire qui contient un fichier `SKILL.md` obligatoire :

```text
.agents/skills/<skill-name>/
├── SKILL.md
├── references/       références détaillées optionnelles
├── scripts/          assistants déterministes optionnels
└── assets/           modèles de sortie optionnels
```

Le nom du répertoire et le champ frontmatter `name` doivent utiliser des minuscules, l'anglais et le format kebab-case.

La propriété `description` du frontmatter sert au routage. Elle doit expliquer ce que fait le skill et dans quels cas il s'applique. Elle doit être suffisamment précise pour éviter l'activation sur des demandes voisines mais différentes.

### `.agents/references/`

Les références contiennent le matériel détaillé qui ne doit pas être chargé pour chaque tâche. Les exemples Kafka indiquent les classes, méthodes et tests précis à imiter. Un skill doit indiquer quelle référence consulter et dans quelles circonstances.

### `.agents/evals/`

Les scénarios d'évaluation servent à vérifier manuellement le routage et le comportement. Les exécuter dans des sessions neuves ou des copies temporaires lorsque le scénario écrit des fichiers.

### `scripts/`

Le script au niveau du dépôt crée actuellement le lien des skills pour Claude Code. Les scripts qui transforment ou valident les projets générés doivent rester déterministes et rapporter leurs résultats observés.

## Catalogue des skills

| Skill | À utiliser lorsque |
|---|---|
| `understand-eda-project` | La demande traverse plusieurs couches, la configuration, le packaging ou les modules EDA et nécessite une analyse d'impact. |
| `create-springboot-application` | La demande est générale et la forme de l'application n'est pas encore explicite. |
| `create-springboot-web` | La demande concerne un CRUD simple ou une fonctionnalité HTTP + Nuxt sans messagerie. |
| `create-springboot-soa` | La demande définit une capacité métier, des règles métier, une frontière de service explicite ou des consommateurs externes. |
| `create-springboot-producer` | La demande publie des événements dans Kafka. |
| `create-springboot-consumer` | La demande consomme des événements Kafka. |
| `add-listener-control` | La demande ajoute l'état, la pause/reprise, le démarrage/arrêt, le lag ou les erreurs d'un listener. |
| `write-springboot-tests` | La demande ajoute ou corrige des tests unitaires, MVC, repository ou Kafka. |
| `verify-eda-application` | L'implémentation est terminée et doit être vérifiée avec un rapport factuel. |
| `derive-from-template` | L'utilisateur veut une nouvelle application séparée copiée à partir de ce dépôt. |

Les skills peuvent être combinés. Par exemple, un consommateur avec une interface de contrôle utilise :

```text
create-springboot-consumer
add-listener-control
write-springboot-tests
verify-eda-application
```

Le skill d'application générale sert de routeur. Il ne doit pas remplacer les workflows spécialisés.

## Rédiger une demande efficace

Une IA fonctionne mieux lorsque la demande précise le résultat attendu et les décisions métier importantes. Elle peut déduire les valeurs par défaut propres au dépôt à partir de `AGENTS.md`, mais elle doit poser une question lorsqu'une information manquante change la forme du projet.

Informations utiles :

- si la modification concerne ce dépôt ou une nouvelle application dérivée;
- la capacité métier et le workflow utilisateur;
- les noms et champs des entités;
- les endpoints HTTP et écrans requis;
- les topics, clés, schémas et groupes de consommateurs Kafka;
- la persistance et le propriétaire des données;
- les rôles requis;
- si le résultat doit être déployable indépendamment;
- les tests et le niveau de vérification attendus.

### Exemple : fonctionnalité Web simple

```text
Ajoute un écran CRUD pour des fournisseurs avec code, nom, courriel et état actif.
Utilise le modèle Product existant, exige ROLE_SELECT pour les lectures et les rôles
de mutation correspondants, ajoute la validation, les clés UI anglaises et françaises,
les tests MVC et la vérification TypeScript. N'ajoute pas Kafka.
```

L'IA doit sélectionner `create-springboot-web`, réutiliser la tranche verticale de Product et terminer avec le comportement de `write-springboot-tests` et `verify-eda-application`.

### Exemple : consommateur Kafka avec contrôle UI

```text
Crée un consommateur pour APP-Payments-Settled qui met à jour le solde du client.
Utilise eventId pour l'idempotence métier, accuse réception seulement après le succès
de la transaction en base, route les échecs vers une DLT dédiée et ajoute une interface
simple pour voir l'état et mettre le listener en pause ou en reprise.
```

L'IA doit utiliser les skills du consommateur, du contrôle de listener, des tests et de la vérification. Elle ne doit pas exposer la réinitialisation des offsets simplement parce qu'un contrôle de listener est demandé.

### Exemple : nouvelle application à partir du template

```text
Crée une nouvelle application de facturation à partir de ce template dans ../billing,
avec groupId com.example, artifactId billing et package com.example.billing.
Conserve le module Web CRUD, supprime Kafka, Flink, Hazelcast et JasperReports,
et inclus les tests requis et le README.
```

L'IA doit utiliser `derive-from-template`, demander les valeurs d'identité ou de destination manquantes, exécuter d'abord le dry-run et effectuer la suppression des modules dans le répertoire dérivé.

## Flux de travail standard

### Classifier la demande

L'IA détermine si la demande concerne :

- une modification de l'application courante;
- un nouveau module;
- une application séparée dérivée du template;
- une modification documentaire uniquement.

Elle ne doit pas créer un nouveau projet lorsque l'utilisateur demande seulement une fonctionnalité dans le dépôt actuel.

### Inspecter le modèle le plus proche

L'IA lit l'implémentation existante la plus proche avant de créer une abstraction. Exemples :

- `ProductController` et le frontend Product pour un CRUD simple;
- `PipelineController` et `PipelineSrv` pour une capacité métier;
- `KafkaPipelineListener` et `ProcessorSrv` pour les consommateurs;
- `PipelineSrv#publish` pour les producteurs;
- la page Operations et `KafkaListenerEndpointRegistry` pour le contrôle des listeners;
- `AbstractMVC` et les classes de tests numérotées pour les tests.

### Énoncer les hypothèses et le plan

L'IA doit indiquer :

- le ou les skills sélectionnés;
- si le backend utilise le style CRUD simple ou capacité métier;
- les fichiers qu'elle prévoit modifier;
- les valeurs par défaut utilisées;
- les tests qui définissent la fin de la tâche.

Poser une seule question regroupée lorsque l'information manquante change l'architecture. Ne pas demander une information déjà disponible dans le dépôt.

### Implémenter une tranche verticale

Une fonctionnalité complète comprend normalement les couches applicables :

```text
Contrat d'API
    ↓
Contrôleur Spring
    ↓
Service applicatif ou repository
    ↓
Base de données / Kafka / adaptateur externe
    ↓
Tests
    ↓
Types, service et page Nuxt lorsqu'une interface est requise
```

Ne pas créer des classes placeholders déconnectées. Si une couche n'est pas nécessaire, expliquer pourquoi elle est omise.

### Vérifier et rapporter

La réponse finale doit lister :

- les fichiers modifiés;
- les commandes exactes exécutées;
- les résultats PASS ou FAIL observés;
- les vérifications non exécutées et leur raison;
- les risques ou limites de production restants.

L'IA ne doit jamais affirmer qu'un test ou une construction a réussi sans en avoir observé le résultat.

## Dériver une nouvelle application

Le workflow de dérivation crée un nouveau répertoire à l'extérieur du dépôt courant. Il ne doit jamais renommer les packages ou supprimer des modules dans le template lui-même.

### Prérequis

- Python 3.9 ou plus récent;
- JDK 25;
- Maven ou le Maven wrapper;
- Node.js 24 lorsque le frontend est conservé;
- permission d'écriture dans le répertoire cible;
- accès réseau lorsque les dépendances ne sont pas en cache.

### Dry-run

Exécuter depuis la racine du template :

```powershell
py -3 .agents/skills/derive-from-template/scripts/derive.py --dry-run `
  --target ..\billing `
  --group-id com.example `
  --artifact-id billing `
  --package com.example.billing `
  --display-name Billing
```

Sur les systèmes de type Unix, utiliser `python3` au lieu de `py -3` et terminer les lignes continuées par `\` plutôt que par l'accent grave de PowerShell (`` ` ``).

Examiner les remplacements prévus avant de relancer la commande sans `--dry-run`.

Le script ne copie pas les répertoires générés, `.claude/`, `doc/todo/`, `.agents/evals/` ni `.agents/CHANGELOG.md`. Dans le projet dérivé, relancer le script de configuration de Claude Code pour recréer `.claude/skills`.

### Suppression des modules

Après la copie, travailler dans le répertoire cible. Lire l'inventaire des modules copié et supprimer les modules optionnels dans l'ordre documenté. Compiler après chaque suppression importante :

```text
./mvnw -q test-compile
```

Kafka et Hazelcast sont couplés dans la conception actuelle du pipeline. Conserver Kafka tout en supprimant Hazelcast constitue une refonte, et non une simple suppression.

### Vérification du projet dérivé

Depuis le projet dérivé :

```text
./mvnw test
cd src/frontend && npm install && npm run typecheck
cd ../.. && ./mvnw install -DskipTests
```

Exécuter l'analyse des noms résiduels du skill de dérivation et résoudre chaque nom inattendu du template. Ne pas considérer l'infrastructure de démonstration comme prête pour la production sans remplacer le secret JWT de démonstration, les services embarqués, les utilisateurs en mémoire et les hypothèses de déploiement.

## Tests

Le projet utilise des classes de tests numérotées :

```text
T<NNNN>_<Subject>_<UT|IT|EXP>_Tests.java
```

Utiliser le prochain numéro libre dans la bande correspondant à la couche testée. La configuration Maven par défaut inclut `*_UT_Tests.java` et exclut `*_IT_Tests.java` ainsi que `*_EXP_Tests.java`.

Attentes importantes :

- les endpoints sécurisés incluent un cas sans autorisation;
- une nouvelle validation renvoie la réponse 400 documentée;
- les événements Kafka dupliqués ne répètent pas les effets persistants;
- un traitement Kafka en échec n'est pas accusé prématurément;
- les retries et la DLT sont testés lorsqu'ils font partie de la fonctionnalité;
- les tests Kafka partagés utilisent des noms de topics uniques;
- les tests évitent les `sleep` arbitraires lorsqu'un événement ou une condition peut être attendu.

Exécuter d'abord un test ciblé, puis la suite complète :

```text
./mvnw -Dtest=<TestClass> test
./mvnw test
```

Pour les modifications frontend :

```text
cd src/frontend
npm run typecheck
npm run build
```

Le frontend empaqueté possède un piège lié aux sorties obsolètes : supprimer `src/main/resources/static/app/.jamstack` avant de reconstruire le JAR après une modification frontend.

## Sécurité et limites opérationnelles

L'IA peut inspecter et modifier les fichiers du dépôt selon la demande de l'utilisateur, mais elle doit demander confirmation avant :

- de supprimer des données importantes;
- de réinitialiser des offsets Kafka;
- de supprimer des topics ou des ressources Docker;
- de modifier l'authentification ou les autorisations;
- de modifier la configuration de déploiement de type production;
- d'écrire dans un nouveau répertoire externe;
- d'introduire des services externes ou des identifiants.

Ne jamais committer de secrets. Le secret JWT de démonstration et les utilisateurs en mémoire ne conviennent pas à la production.

Le contrôle des listeners doit exposer uniquement les actions opérationnelles demandées. Pause/reprise et état n'impliquent pas l'autorisation d'exposer la réinitialisation des offsets, la suppression de topics ou l'administration arbitraire du broker.

## Dépannage

### Claude ne voit pas les skills

Depuis la racine du dépôt, exécuter :

```powershell
pwsh -File scripts/setup-claude-skills.ps1
```

Sous Windows PowerShell 5.1 : `powershell -ExecutionPolicy Bypass -File scripts/setup-claude-skills.ps1`. Sous Unix : `sh scripts/setup-claude-skills.sh`.

Vérifier ensuite que `.claude/skills` est un lien symbolique ou une jonction pointant vers `.agents/skills`, puis redémarrer Claude Code dans une nouvelle session.

### Codex ne sélectionne pas un skill

Vérifier le frontmatter du skill :

```markdown
---
name: skill-name
description: Explain what the skill does and when it applies.
---
```

Rendre la description précise et distinguer le skill des workflows voisins. Lors d'un test, demander explicitement le skill par son nom.

### Une application dérivée contient encore des noms du template

Examiner la sortie de l'analyse des noms résiduels. Les noms dans `doc/`, `LICENSE` et `drivers/` peuvent décrire volontairement le template. Les noms inattendus dans le code source, la configuration, les packages ou les fichiers de déploiement doivent être résolus ou justifiés explicitement.

### Une nouvelle page n'apparaît pas dans l'interface

Vérifier que :

1. la page Nuxt, le service TypeScript et les types existent;
2. les deux fichiers de traduction contiennent les clés;
3. le menu de navigation contient l'entrée;
4. `.jamstack` a été supprimé avant le packaging;
5. `npm run typecheck` et la construction frontend ont réussi.

### Un consommateur Kafka échoue continuellement

Vérifier le gestionnaire d'erreurs du consommateur, l'enregistrement DLT, l'ordre de l'acknowledgement, la clé d'idempotence de l'événement et la configuration topic/groupe. Lire `.agents/references/kafka-exemplars.md` et le guide pertinent sous `doc/fr/` avant de modifier les retries ou le comportement transactionnel.

## Maintenir la configuration IA

Lorsqu'on modifie l'architecture du dépôt ou un workflow récurrent :

1. mettre à jour `AGENTS.md` si la règle est générale;
2. mettre à jour ou ajouter un skill ciblé si le workflow est réutilisable;
3. déplacer les détails dans une référence lorsque `SKILL.md` deviendrait trop volumineux;
4. mettre à jour `.agents/evals/scenarios.md` lorsque le routage ou le comportement change;
5. mettre à jour `.agents/CHANGELOG.md` avec la raison du changement;
6. exécuter les vérifications pertinentes dans une session IA neuve.

Conserver une seule copie canonique de chaque skill sous `.agents/skills`. Ne pas modifier des fichiers via le lien `.claude/skills` comme s'il s'agissait d'une deuxième copie.

## Premier prompt recommandé

Pour l'intégration d'un nouveau collègue, utiliser :

```text
Lis AGENTS.md, .agents/project-context.md et les skills pertinents. Explique
quel workflow tu utiliserais pour cette demande, quel modèle existant tu
réutiliserais, quels fichiers tu prévois modifier et quelles commandes de
vérification tu exécuterais. Ne modifie pas encore les fichiers.
```

Ce prompt permet de vérifier la compréhension de l'IA avant d'autoriser l'implémentation.
