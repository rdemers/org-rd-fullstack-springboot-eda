---
name: create-springboot-web
description: Add a CRUD entity or simple Web feature end to end — table, JPA entity, repository, secured REST controller, Nuxt/Vuetify pages, translations and MVC tests — following the Product example. Use for requests such as "CRUD screen", "new entity" or "management page". Not for business rules spanning several entities (use create-springboot-soa) or anything involving Kafka.
---

# Create a CRUD / simple Web feature

Do not introduce Kafka, Flink or Hazelcast unless the user explicitly requests event-driven behavior or distributed state.

## 1. Plan

Clarify or assume (defaults in `AGENTS.md`):

- the entity name (singular, e.g. `Supplier`) and the URL path (plural, e.g. `/suppliers`);
- fields with type, required/optional, length, uniqueness (one **business key**, e.g. `code`);
- operations needed (default: list, search by business key, detail, create, update, delete);
- roles (default: `ROLE_SELECT` / `ROLE_INSERT` / `ROLE_UPDATE` / `ROLE_DELETE`);
- whether demo rows are wanted (default: no);
- whether a business rule exists. If yes, switch to the *business capability* style (`create-springboot-soa`); do not put the rule in the controller or the Vue page.

Ask only for the entity fields when they are not given.

## 2. Implement

Follow **`references/crud-vertical-slice.md`** row by row. It lists the 18 files to create or edit (schema ×2, entity, repository, controller, exception handler, TS type, TS service, form component, 3 pages, menu, 2 translation files, MVC test) using `Product` as the model.

Rules:

- controllers handle HTTP, repositories handle persistence, pages delegate HTTP calls to services;
- new endpoints use `@Valid` + Bean Validation and return consistent statuses (201, 200, 204, 400, 404, 409);
- every mutation is protected with `@PreAuthorize`;
- the UI refreshes from the backend response; errors are shown with `useSnackbar`;
- the static Nuxt packaging flow is preserved.

## 3. Verify

```text
./mvnw -Dtest=T8<NN>0_<Entity>Controller_UT_Tests test
cd src/frontend && npm run typecheck
```

For a visual check in the JAR, delete `src/main/resources/static/app/.jamstack` then run `./mvnw install -DskipTests`. Report the commands and observed results (see `verify-eda-application`).
