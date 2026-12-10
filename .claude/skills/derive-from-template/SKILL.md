---
name: derive-from-template
description: Create a NEW, separate Spring Boot + Nuxt application by copying this template, renaming package and Maven coordinates, and removing unneeded modules (Kafka, Flink, Hazelcast, JasperReports). Use for a new application from this template or a new project derived from this repository. Not for adding a feature inside this repository.
---

# Derive a new application from the template

The result is a new directory outside this repository, with its own package, Maven coordinates and only the modules the user needs. Renaming is done by a script (deterministic); module removal is done by you, following an inventory.

## 1. Collect the inputs (ask once, grouped)

| Input | Example | Default if the user does not say |
|---|---|---|
| Target directory | `../facturation` | none — ask |
| Maven `groupId` | `com.lotoquebec` | none — ask |
| Maven `artifactId` (kebab-case) | `facturation` | none — ask |
| Root Java package | `com.lotoquebec.facturation` | `<groupId>.<artifactId without dashes>` (propose it) |
| Display name | `Facturation` | `<groupId>.<artifactId>` |
| Modules to keep | Kafka/EDA pipeline, Flink, Hazelcast, JasperReports, demo CRUD entities, demo data | ask; propose **web CRUD only** when the user describes no messaging need |

Kafka and Hazelcast form one block with the pipeline (see the inventory). If the user wants Kafka without Hazelcast, say that it is a redesign of `PipelineSrv`, not a removal, and confirm before going further.

Do not start until target, `groupId`, `artifactId` and package are known.

## 2. Run the script (from the template root)

```text
python3 .agents/skills/derive-from-template/scripts/derive.py --dry-run \
    --target <dir> --group-id <groupId> --artifact-id <artifactId> --package <package> [--display-name "<name>"]
```

Review the plan, then run the same command without `--dry-run`. On Windows use `py -3` instead of `python3`.

The script:

- copies the template without `target/`, `log/`, `node_modules/`, `.nuxt/`, `.output/`, generated `static/app/`, `.git/`, IDE folders and this skill;
- moves `src/{main,test}/java/org/rd/fullstack/springbooteda` to the new package path;
- replaces the package, the nested `org.rd.fullstack.springbooteda.*` properties of both `application.yml`, the `ORG_RD_FULLSTACK_SPRINGBOOTEDA_*` environment variables, Maven coordinates, image names, Kubernetes names, consumer group, log file and UI title;
- renames files that carry the artifact name (e.g. `deploy/eks/springboot-eda.yaml`);
- moves the template README to `doc/template-README.md`, writes a new `README.md` and banner, rewrites the *Project scope* of `AGENTS.md`, and moves the module inventory to `.agents/references/module-inventory.md`;
- does **not** rewrite `doc/`, `LICENSE`, `drivers/` (they describe the template);
- keeps the JWT claim `rd.roles` on purpose: the test token in `AbstractMVC` embeds it. Renaming it means regenerating that token.

Exit code `2` means residual template names were found and listed. Resolve each one (typically `<developers>` in `pom.xml`: replace with the user's team or remove it, and the `<description>`), or explain why it stays.

## 3. Remove the modules not kept

Work **in the target directory**. Follow `.agents/references/module-inventory.md` in its order (JasperReports → Flink → EDA core), and compile after each module:

```text
./mvnw -q test-compile
```

Fix every unresolved symbol before moving to the next module. When the EDA core is removed, also update the derived `AGENTS.md` and delete the Kafka skills as listed in the inventory.

## 4. Replace the demo domain (only if asked)

If the user named business entities, add them with `create-springboot-web` (simple CRUD) or `create-springboot-soa` (business capability), then remove the demo entities they do not want (`Person`, `Product`, `Inventory`, `Request`) using the same vertical-slice checklist in reverse.

## 5. Verify and report

In the target directory:

```text
./mvnw test
cd src/frontend && npm install && npm run typecheck
cd ../.. && ./mvnw install -DskipTests      # builds the Nuxt app into the JAR
rg -ni --glob '!doc/**' --glob '!node_modules/**' --glob '!target/**' 'springbooteda|springboot-eda|org\.rd\.fullstack' .
```

Report: inputs used, modules kept and removed, script output summary (residuals and how each was resolved), commands run with observed results, checks skipped and why, and what remains before production (JWT secret, embedded infrastructure, deployment manifests, `doc/` still describing the template).

Do not initialise Git, push or create remote repositories unless the user asks.
