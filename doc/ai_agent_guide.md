# AI Agent Guide

> Part of the project documentation for `org-rd-fullstack-springboot-eda`. See the [project README](../README.md).

**Scope:** how to use the repository's AI-agent configuration with Codex, Claude Code and other coding assistants that support repository instructions and Agent Skills.

The configuration is designed to help an AI understand this Spring Boot, Nuxt and event-driven architecture project before it creates or changes code.

## Table of contents

- [Overview](#overview)
- [AI basics](#ai-basics)
- [First-time setup](#first-time-setup)
- [Collaboration loop](#collaboration-loop)
- [Prompt patterns](#prompt-patterns)
- [Understanding an AI response](#understanding-an-ai-response)
- [Team workflow](#team-workflow)
- [Common beginner mistakes](#common-beginner-mistakes)
- [AI surfaces](#ai-surfaces)
- [Repository files and responsibilities](#repository-files-and-responsibilities)
- [Skill catalog](#skill-catalog)
- [Writing effective requests](#writing-effective-requests)
- [Standard workflow](#standard-workflow)
- [Deriving a new application](#deriving-a-new-application)
- [Testing](#testing)
- [Security and operational boundaries](#security-and-operational-boundaries)
- [Troubleshooting](#troubleshooting)
- [Maintaining the AI configuration](#maintaining-the-ai-configuration)
- [Recommended first prompt](#recommended-first-prompt)

## Overview

The repository contains four layers of AI guidance:

```text
AGENTS.md
    Shared repository rules and definition of done

CLAUDE.md
    Claude Code entry point that imports AGENTS.md

.agents/skills/<skill>/SKILL.md
    Reusable workflows selected for a user request

.agents/references/
    Detailed technical exemplars and project-specific reference material
```

The application code remains the source of truth for implementation details. The AI files explain how to inspect that code, which patterns to reuse and how to verify a change.

## AI basics

An AI coding assistant is not only a chat window. For this repository, think of it as a model operating with a controlled context:

```text
Model
  + repository instructions
  + selected skill
  + relevant source and references
  + available tools
  + user permissions and approval boundaries
  = agent session
```

The main terms are:

| Term | Meaning in this repository |
|---|---|
| Model | The language model that reads context, reasons and produces text or code. |
| Agent | The model operating with instructions, repository context and tools to complete a task. |
| Prompt | The user's request and any immediate constraints for the current task. |
| `AGENTS.md` | Durable repository rules that apply broadly to coding work. |
| `CLAUDE.md` | Claude Code entry point that imports the shared repository rules. |
| Skill | A focused, reusable workflow selected when a request matches its description. |
| Reference | Detailed project knowledge loaded only when the selected skill needs it. |
| Tool | A capability such as reading files, editing files, running a command or using a connector. |
| MCP | A protocol and server pattern for exposing controlled external tools or data to an agent. |
| Context | The instructions, files, command output and conversation details currently visible to the model. |
| Verification | Evidence from tests, builds, inspections or other checks that supports a claim. |

An AI does not permanently learn the project from one conversation. The repository files are what make the project knowledge repeatable for the team.

Not every Markdown file is automatically loaded:

- `AGENTS.md` and `CLAUDE.md` are entry-point instruction files for their respective tools;
- a skill's name and description help the AI decide whether to load the skill;
- the full `SKILL.md` is loaded when the skill applies;
- references are loaded only when the skill directs the AI to use them;
- `README.md` and files under `doc/` are documentation the AI can inspect when relevant.

This progressive loading keeps routine tasks focused and prevents every task from receiving the entire repository manual.

## First-time setup

A beginner should use the following sequence on a fresh checkout.

### 1. Confirm the repository and tools

Open a terminal at the repository root and check the working tree:

```text
git status --short
rg --files -g 'AGENTS.md' -g 'CLAUDE.md' -g 'SKILL.md'
```

Read these files in order:

1. `README.md` for how the application runs;
2. `AGENTS.md` for the rules the AI must follow;
3. `.agents/project-context.md` for the project map;
4. this guide for the AI workflow;
5. the selected skill and its references for the specific task.

Do not start by asking the AI to change code. First confirm that it can find the repository instructions.

### 2. Prepare Claude Code when needed

If using Claude Code, run the setup script described in [AI surfaces](#ai-surfaces). The canonical skills remain under `.agents/skills`; `.claude/skills` is only a local access link.

If the setup script reports a permission problem, use its junction fallback on Windows or the symbolic-link command on Unix-like systems. Do not copy and independently edit every skill under `.claude/skills`.

### 3. Start with a read-only orientation prompt

Use this prompt before authorizing implementation:

```text
Read AGENTS.md, .agents/project-context.md and doc/ai_agent_guide.md.
Do not edit files. Summarize the architecture, list the relevant skills for
my request, identify the closest existing implementation and propose the
verification commands you would run.
```

The expected result is an explanation and a plan, not a code diff.

### 4. Check the proposed scope

Before implementation, make sure the AI understands whether the request is:

- a change inside this application;
- a new module;
- a new application derived from the template;
- a documentation or configuration change.

This single distinction prevents a common beginner mistake: asking for a "new application" and receiving a feature added to the current application, or asking for a feature and receiving an unnecessary new project.

## Collaboration loop

Use a staged collaboration loop for anything larger than a one-line change:

```text
Explain → Plan → Approve → Implement → Verify → Review
```

### Explain

Ask the AI to describe what it found and which repository patterns apply. This is useful when you are still learning the project.

### Plan

Ask for the intended files, assumptions, selected skills, risks and verification commands. A plan should be specific enough for a teammate to review.

### Approve

Authorize implementation only after the scope is correct. Approval for one feature does not automatically authorize destructive operations, production changes, offset resets or external writes.

### Implement

Ask for a coherent vertical slice. The AI should update the applicable backend, frontend, configuration, tests and documentation together instead of leaving disconnected placeholders.

### Verify

Require exact commands and observed results. A statement such as "the tests should pass" is not evidence that they passed.

### Review

Inspect the diff, especially security, data consistency, generated files, topic names, error handling and tests. Ask the AI to explain any file you do not recognize.

For a small change, the loop can be condensed into one prompt. For a new application or cross-cutting feature, keep the stages separate.

## Prompt patterns

The following patterns help beginners control the level of autonomy.

### Understand only

```text
Explain how the existing Kafka listener works. Read the relevant files and
documentation, but do not modify anything. Include the listener id, topic,
consumer group, acknowledgement mode, retry/DLT behavior and tests that cover it.
```

### Plan only

```text
Plan the addition of a supplier CRUD feature. Select the appropriate skill,
identify the existing Product pattern, list every file you expect to change,
state assumptions and propose focused verification commands. Do not edit files.
```

### Implement with boundaries

```text
Implement the approved plan for the supplier CRUD feature. Stay within this
repository, do not add Kafka, preserve the existing security roles, add the
backend and Nuxt vertical slice, write the MVC test and run the focused checks.
Report files changed and observed results.
```

### Diagnose without fixing

```text
Diagnose why T8200_ProductController_UT_Tests fails. Inspect the test output
and relevant source. Explain the root cause and propose a fix, but do not edit files.
```

### Review a change

```text
Review the current working tree for correctness and regressions. Check the
diff against AGENTS.md, security, validation, Kafka acknowledgement/idempotency,
frontend packaging and tests. Report findings with severity and file locations;
do not modify files.
```

### Ask for a derived application

```text
Plan a new separate application derived from this template. Use target ../billing,
groupId com.example, artifactId billing and package com.example.billing. Keep only
the Web CRUD capability. Run the dry-run first and stop before writing until I
confirm the plan.
```

Good prompts specify the desired outcome, the boundary, what must not happen and the evidence required at the end.

## Understanding an AI response

Beginners should look for five elements in a useful AI response:

| Element | What to check |
|---|---|
| Scope | Does it say what it changed and what it intentionally did not change? |
| Assumptions | Are missing decisions stated instead of hidden? |
| Evidence | Are commands and observed results listed? |
| Risks | Are security, data consistency, deployment and production limitations called out? |
| Next action | Is it clear what remains for the user or reviewer? |

Treat these phrases as signals that more information is needed:

- "I assume..." — verify that the assumption is acceptable;
- "I could not run..." — understand why and decide whether the check is required;
- "This should work..." — ask for an actual verification result;
- "For production..." — identify which demonstration defaults must be replaced;
- "I changed several files..." — inspect the full diff, not only the summary.

A concise answer is not necessarily a complete answer. For implementation work, the final report should make the result reproducible by another teammate.

## Team workflow

Treat the AI configuration as shared project code:

1. make changes on a branch;
2. keep `AGENTS.md`, skills and references in the repository;
3. do not commit the local `.claude/skills` link;
4. review changes to routing descriptions carefully;
5. update evaluation scenarios when a skill's behavior changes;
6. include documentation and verification results in the pull request;
7. ask a teammate to try one realistic prompt in a fresh session.

When a new recurring workflow appears, decide where it belongs:

| Need | Best location |
|---|---|
| One request only | The current prompt or conversation |
| Rule for this repository | `AGENTS.md` |
| Repeatable task with a recognizable goal | A focused `.agents/skills/<name>/SKILL.md` |
| Detailed schema, policy or exemplar | A skill `references/` file or `.agents/references/` |
| Deterministic transformation or check | A script |
| External live data or controlled action | An authorized tool or MCP server |

Do not turn every useful explanation into a skill. A skill is valuable when the workflow repeats and its instructions change the AI's decisions.

## Common beginner mistakes

- Asking for implementation before explaining whether the result belongs in this repository or a new application.
- Giving a vague request and assuming the AI knows the business fields, roles or topic contract.
- Adding Kafka, Flink or Hazelcast to a simple Web feature without a requirement for asynchronous or distributed behavior.
- Treating generated code as correct because it looks plausible.
- Accepting a PASS claim without a command and observed output.
- Editing `.claude/skills` directly and creating a second copy of the canonical skill.
- Forgetting the frontend translation files or the stale `.jamstack` output when packaging the JAR.
- Using a Kafka offset as an idempotency key.
- Exposing offset reset or topic deletion when only pause/resume was requested.
- Sharing secrets in a prompt, log, issue or commit.
- Asking the AI to make a broad refactor when a focused vertical slice would solve the problem.

When in doubt, ask the AI to explain the plan and risks before asking it to edit.

## AI surfaces

### Codex

Codex uses `AGENTS.md` as repository guidance and discovers repository-local skills under `.agents/skills/`.

When a request matches a skill description, the AI can load that skill's `SKILL.md` and any references that it directs the AI to read.

Use Codex for tasks such as:

- understanding the repository architecture;
- implementing a backend or frontend feature;
- creating Kafka producers and consumers;
- adding listener controls;
- writing tests;
- deriving a new application from the template;
- reviewing and verifying a change.

### Claude Code

Claude Code reads `CLAUDE.md`. This file imports the shared `AGENTS.md`, so repository rules are not duplicated.

Claude Code expects skills under `.claude/skills/`. The canonical copies are stored under `.agents/skills/`; `.claude/skills` is a local directory link created after cloning.

Run the setup script from the repository root:

```powershell
pwsh -File scripts/setup-claude-skills.ps1                               # PowerShell 7
powershell -ExecutionPolicy Bypass -File scripts/setup-claude-skills.ps1 # Windows PowerShell 5.1
```

The script creates a symbolic link when permitted and falls back to a Windows junction. It can be run again safely: an existing link is replaced, a real directory is never deleted. The `.claude/` directory is ignored by Git so the skills are not duplicated in the repository.

On Unix-like systems:

```bash
sh scripts/setup-claude-skills.sh
```

After setting up the link, start a new Claude Code session at the repository root.

## Repository files and responsibilities

### `AGENTS.md`

`AGENTS.md` contains durable project rules. It defines:

- the project scope and template role;
- Java, Maven and Node prerequisites;
- backend and frontend locations;
- the simple CRUD versus business capability decision;
- Kafka and EDA reliability rules;
- default security roles and database assumptions;
- verification commands;
- the definition of done;
- the available skills.

The AI should read this file before changing code. Keep it concise and focused on rules that apply to most tasks.

### `CLAUDE.md`

`CLAUDE.md` is intentionally small. It points Claude Code to the shared instructions and explains how to initialize the local skills link.

Do not maintain a second copy of the repository rules in `CLAUDE.md`.

### `.agents/project-context.md`

This file provides a compact map of the repository:

- important directories;
- modules and their coupling;
- test-number bands;
- existing operational patterns;
- important technical references.

Use it to orient an AI before reading large parts of the source tree.

### `.agents/skills/`

Each skill is a directory with a required `SKILL.md` file:

```text
.agents/skills/<skill-name>/
├── SKILL.md
├── references/       optional detailed guidance
├── scripts/          optional deterministic helpers
└── assets/           optional output templates
```

The directory name and frontmatter `name` must use lowercase English kebab-case.

The `description` in the frontmatter is a routing contract. It should explain what the skill does and when it applies. Keep it specific enough to avoid triggering on unrelated requests.

### `.agents/references/`

References contain detailed material that should not be loaded for every task. The Kafka exemplars document exact classes, methods and tests to imitate. A skill should link to a reference and say when it is required.

### `.agents/evals/`

The evaluation scenarios are manual routing and behavior checks. Run them in fresh sessions or throw-away copies when the scenario writes files.

### `scripts/`

The repository-level setup script currently creates the Claude Code skills link. Scripts that transform or validate generated projects should remain deterministic and should report their observed results.

## Skill catalog

| Skill | Use it when |
|---|---|
| `understand-eda-project` | The request crosses several layers, configuration, packaging or EDA modules and needs an impact analysis. |
| `create-springboot-application` | The request is general and the required application shape is not explicit. |
| `create-springboot-web` | The request is a simple CRUD or HTTP + Nuxt feature without messaging. |
| `create-springboot-soa` | The request defines a business capability, business rules, an explicit service boundary or external consumers. |
| `create-springboot-producer` | The request publishes events to Kafka. |
| `create-springboot-consumer` | The request consumes Kafka events. |
| `add-listener-control` | The request adds listener status, pause/resume, start/stop, lag or error controls. |
| `write-springboot-tests` | The request adds or repairs unit, MVC, repository or Kafka tests. |
| `verify-eda-application` | The implementation is complete and must be checked and reported factually. |
| `derive-from-template` | The user wants a new separate application copied from this repository. |

Skills can be combined. For example, a consumer with a control screen uses:

```text
create-springboot-consumer
add-listener-control
write-springboot-tests
verify-eda-application
```

The general application skill is a router. It should not replace the specialized workflows.

## Writing effective requests

An AI works best when the request states the desired outcome and the important business decisions. It can infer repository-specific defaults from `AGENTS.md`, but it should ask when a missing choice changes the project shape.

Useful information includes:

- whether the change belongs in this repository or a new derived application;
- the business capability and user workflow;
- entity names and fields;
- required HTTP endpoints and UI screens;
- Kafka topics, keys, schemas and consumer groups;
- persistence and ownership of data;
- required roles;
- whether the result must be independently deployable;
- expected tests and verification level.

### Example: simple Web feature

```text
Add a CRUD screen for suppliers with code, name, email and active status.
Use the existing Product pattern, require ROLE_SELECT for reads and the matching
mutation roles, add validation, English and French UI keys, MVC tests and
frontend type checking. Do not add Kafka.
```

The AI should select `create-springboot-web`, reuse the Product vertical slice and finish with `write-springboot-tests` and `verify-eda-application` behavior.

### Example: Kafka consumer with UI control

```text
Create a consumer for APP-Payments-Settled that updates the customer balance.
Use eventId for business idempotency, acknowledge only after the database
transaction succeeds, route failures to a dedicated DLT and add a simple UI
to view status and pause or resume the listener.
```

The AI should use the consumer, listener-control, test and verification skills. It should not expose offset reset merely because listener control was requested.

### Example: new application from the template

```text
Create a new billing application from this template in ../billing, with
groupId com.example, artifactId billing and package com.example.billing.
Keep the Web CRUD module, remove Kafka, Flink, Hazelcast and JasperReports,
and include the required tests and README.
```

The AI should use `derive-from-template`, ask for any missing target or identity values, run the dry run first and perform module removal in the derived directory.

## Standard workflow

### Classify the request

The AI determines whether the request is:

- a change inside the current application;
- a new module;
- a separate application derived from the template;
- a documentation-only change.

It should not create a new project when the user only requested a feature in the current repository.

### Inspect the closest pattern

The AI reads the nearest existing implementation before creating an abstraction. Examples include:

- `ProductController` and the Product frontend for simple CRUD;
- `PipelineController` and `PipelineSrv` for a business capability;
- `KafkaPipelineListener` and `ProcessorSrv` for consumers;
- `PipelineSrv#publish` for producers;
- the operations page and `KafkaListenerEndpointRegistry` for listener control;
- `AbstractMVC` and the numbered test classes for tests.

### State assumptions and plan

The AI should state:

- which skill or skills it selected;
- whether the backend uses simple CRUD or business-capability layering;
- which files it expects to change;
- which defaults it is using;
- which tests define completion.

Ask one grouped clarification question when a missing value changes the architecture. Avoid asking for information already available in the repository.

### Implement a vertical slice

A complete feature normally includes the applicable layers:

```text
API contract
    ↓
Spring controller
    ↓
Application service or repository
    ↓
Database / Kafka / external adapter
    ↓
Tests
    ↓
Nuxt types, service and page when a UI is required
```

Do not create disconnected placeholder classes. If a layer is not required, explain why it is omitted.

### Verify and report

The final response should list:

- files changed;
- exact commands run;
- observed PASS or FAIL results;
- checks that were not run and why;
- remaining risks or production limitations.

The AI must not claim that a test or build passed without observing the result.

## Deriving a new application

The template derivation workflow creates a new directory outside the current repository. It must not rename packages or remove modules in the template itself.

### Prerequisites

- Python 3.9 or newer;
- JDK 25;
- Maven or the Maven wrapper;
- Node.js 24 when the frontend is retained;
- write permission for the target directory;
- network access when dependencies are not cached.

### Dry run

Run from the template root:

```powershell
py -3 .agents/skills/derive-from-template/scripts/derive.py --dry-run `
  --target ..\billing `
  --group-id com.example `
  --artifact-id billing `
  --package com.example.billing `
  --display-name Billing
```

On Unix-like systems, use `python3` instead of `py -3` and end continued lines with `\` instead of the PowerShell backtick (`` ` ``).

Review the planned replacements before running the command without `--dry-run`.

The script does not copy generated folders, `.claude/`, `doc/todo/`, `.agents/evals/` or `.agents/CHANGELOG.md`. In the derived project, run the Claude Code setup script again to recreate `.claude/skills`.

### Module removal

After copying, work in the target directory. Read the copied module inventory and remove optional modules in its documented order. Compile after each major removal:

```text
./mvnw -q test-compile
```

Kafka and Hazelcast are coupled in the current pipeline design. Keeping Kafka while removing Hazelcast is a redesign, not a simple deletion.

### Derived-project verification

From the derived project:

```text
./mvnw test
cd src/frontend && npm install && npm run typecheck
cd ../.. && ./mvnw install -DskipTests
```

Run the residual scan from the derivation skill and resolve every unexpected template name. Do not treat the demonstration infrastructure as production-ready without replacing the demo JWT secret, embedded services, in-memory users and deployment assumptions.

## Testing

The project uses numbered test classes:

```text
T<NNNN>_<Subject>_<UT|IT|EXP>_Tests.java
```

Use the next free number in the relevant band. The default Maven test configuration includes `*_UT_Tests.java` and excludes `*_IT_Tests.java` and `*_EXP_Tests.java`.

Important test expectations include:

- secured endpoints include an unauthorized request case;
- new validation returns the documented 400 response;
- duplicate Kafka events do not repeat durable effects;
- failed Kafka processing is not acknowledged prematurely;
- DLT and retry behavior are tested when part of the feature;
- shared Kafka tests use unique topic names;
- tests avoid arbitrary sleeps when an event or condition can be awaited.

Run a focused test before the full suite:

```text
./mvnw -Dtest=<TestClass> test
./mvnw test
```

For frontend changes:

```text
cd src/frontend
npm run typecheck
npm run build
```

The packaged frontend has a stale-output trap: remove `src/main/resources/static/app/.jamstack` before rebuilding the JAR after a frontend change.

## Security and operational boundaries

The AI may inspect and modify files in the repository according to the user's request, but it should ask before:

- deleting material data;
- resetting Kafka offsets;
- deleting topics or Docker resources;
- changing authentication or authorization behavior;
- changing production-like deployment configuration;
- writing to a new external target directory;
- introducing external services or credentials.

Never commit secrets. The demo JWT secret and in-memory users are not suitable for production.

Listener control should expose only the requested operational actions. Pause/resume and status do not imply permission to expose offset reset, topic deletion or arbitrary broker administration.

## Troubleshooting

### Claude does not see the skills

From the repository root, run:

```powershell
pwsh -File scripts/setup-claude-skills.ps1
```

On Windows PowerShell 5.1: `powershell -ExecutionPolicy Bypass -File scripts/setup-claude-skills.ps1`. On Unix: `sh scripts/setup-claude-skills.sh`.

Then verify that `.claude/skills` is a symbolic link or junction pointing to `.agents/skills`, and restart Claude Code in a new session.

### Codex does not select a skill

Check the skill's frontmatter:

```markdown
---
name: skill-name
description: Explain what the skill does and when it applies.
---
```

Make the description specific and distinguish the skill from neighboring workflows. Ask explicitly for the skill by name when testing it.

### A derived application still contains template names

Review the residual scan output. Names in `doc/`, `LICENSE` and `drivers/` may intentionally describe the template. Unexpected names in source code, configuration, package paths or deployment files must be resolved or explicitly justified.

### The UI does not show a new page

Check that:

1. the Nuxt page, TypeScript service and types exist;
2. both translation files contain the keys;
3. the navigation menu contains the entry;
4. `.jamstack` was removed before packaging;
5. `npm run typecheck` and the frontend build passed.

### A Kafka consumer fails repeatedly

Check the consumer's error handler, DLT registration, acknowledgement order, event idempotency key and topic/group configuration. Read `.agents/references/kafka-exemplars.md` and the relevant guide under `doc/fr/` before changing retry or transaction behavior.

## Maintaining the AI configuration

When changing the repository architecture or a recurring workflow:

1. update `AGENTS.md` if the rule applies broadly;
2. update or add a focused skill if the workflow is reusable;
3. move detailed material to a reference file when it would make `SKILL.md` too large;
4. update `.agents/evals/scenarios.md` when routing or behavior changes;
5. update `.agents/CHANGELOG.md` with the reason for the change;
6. run the relevant checks in a fresh AI session.

Keep one canonical copy of each skill under `.agents/skills`. Do not edit files through the `.claude/skills` link as a separate copy.

## Recommended first prompt

When onboarding a new colleague, use:

```text
Read AGENTS.md, .agents/project-context.md and the relevant skills. Explain
which workflow you would use for this request, the existing project pattern
you would reuse, the files you expect to change and the verification commands.
Do not edit files yet.
```

This prompt is useful for reviewing the AI's understanding before authorizing implementation.
