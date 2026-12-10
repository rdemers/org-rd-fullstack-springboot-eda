---
name: understand-eda-project
description: Produce a written impact analysis before a cross-cutting change in this repository (several layers, configuration, packaging, Kafka/Flink/Hazelcast behavior) — affected files, patterns to reuse, risks and verification commands. Use before refactors or when unsure where a change belongs. Not needed for a single CRUD entity or a focused bug fix.
---

# Impact analysis before a cross-cutting change

`AGENTS.md` and `.agents/project-context.md` are already the orientation material; this skill turns them into a concrete analysis for **this** request.

## Steps

1. Read `.agents/project-context.md` (paths, modules, test bands). Read `README.md` only if the change touches architecture or packaging.
2. Search the code for the closest existing implementation (`rg` for the class, endpoint, topic or property involved). Read it; do not infer from names.
3. If the change involves Kafka reliability, transactions or persistence, read only the one relevant guide in `doc/fr/` and `.agents/references/kafka-exemplars.md`.
4. Write the analysis below and show it to the user **before editing** when the change touches security, configuration, packaging, deployment or more than one module.

## Output (required)

```markdown
### Impact analysis — <change>
- Layers: backend | frontend | configuration | packaging | deployment
- Modules: core | Kafka/EDA | Flink | Hazelcast | Jasper
- Files to change: <path> — <why> (one line each)
- Patterns reused: <class/file> — <what is reused>
- New abstractions: none | <name> — <why existing ones do not fit>
- Demo → production boundary crossed: no | yes — <what is demo-only today>
- Risks: <ordering, idempotency, security, migration, stale frontend…>
- Verification: <exact commands>
```

Do not assume the embedded sandbox configuration is production-safe; say so explicitly when the request implies production use.
