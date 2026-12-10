---
name: create-springboot-application
description: Entry point for a general request to create a Spring Boot application, service or full-stack feature when the required shape is not yet explicit. Classifies the request and routes to the derive, Web, SOA, producer, consumer or listener-control skills. Not needed when the request already names one of them.
---

# Create a Spring Boot application or feature

Use as the router. This skill decides *which* workflow applies; the selected skills do the work.

## 1. Decide where the result lives

| The user wants… | Go to |
|---|---|
| a **new, separate application** based on this template | `derive-from-template` (then come back here for the features of the new app) |
| a feature **inside this repository** (or inside an already derived app) | continue below |
| a new Maven module in this repository | ask first: the project is a single-module build today |

If it is unclear, ask this single question before anything else.

## 2. Classify the feature

| Signal in the request | Skill |
|---|---|
| Screens + CRUD on a table, no messaging | `create-springboot-web` |
| A business capability with rules, a contract, an owner, other consumers | `create-springboot-soa` |
| Publish events / "envoyer dans Kafka" | `create-springboot-producer` |
| React to events / "consume a topic" | `create-springboot-consumer` |
| Pause, resume, status, lag of a listener | `add-listener-control` |
| Cross-cutting change (several layers, configuration, packaging) | `understand-eda-project` first |
| Always, at the end | `verify-eda-application` |

A request may combine several skills (e.g. SOA service that publishes events → `create-springboot-soa` + `create-springboot-producer`). Keep each concern explicit rather than creating a catch-all implementation.

## 3. Establish the generation contract

Write a short plan before editing. Use the defaults from `AGENTS.md` (*Defaults — ask or assume*) and ask, in one grouped question, only for what has no default (names, entities and fields, modules).

The plan states:

- feature name, target package (sub-package of the root package if any);
- backend style chosen (*simple CRUD* or *business capability*, see `AGENTS.md`) and why;
- endpoints with roles, UI screens and menu entry;
- Kafka topics, keys, schema, groups and direction (if any);
- tables and schema changes;
- tests to add (class names in the right numbering band);
- commands that define completion.

## 4. Implementation expectations

Produce a coherent vertical slice instead of disconnected classes: source, configuration, schema, translations, tests and short documentation. Reuse the project's existing patterns before introducing new abstractions.

Do not add Kafka, Flink, Hazelcast, a database, a frontend or an external service unless the requirements need it. Do not claim production readiness for a generated example without addressing security, resilience, observability, deployment and data consistency.

Finish with `verify-eda-application`: files changed, commands run, observed results, skipped checks and remaining risks.
