---
name: add-listener-control
description: Add a secured API and Nuxt page to observe and control Spring Kafka listeners — status, pause/resume, start/stop, lag and errors — reusing the operations page chain. Use for listener pause/resume, listener dashboards or consumer lag. Not for creating the consumer itself (create-springboot-consumer).
---

# Add listener control

## 1. Reuse the existing chain

`F/pages/operations/index.vue` → `F/services/PipelineService.ts` → `controller/PipelineController` → `srv/PipelineSrv#setPause` → `KafkaListenerPauseEvent` → `srv/KafkaPipelineListener#onKafkaListenerPauseEvent` → `KafkaListenerEndpointRegistry`.

(`F = src/frontend/app/`; details in `.agents/references/kafka-exemplars.md`, section *Operations and observability*.)

For a new listener, prefer a dedicated event (`XxxListenerPauseEvent`) handled by the listener bean, so the controller and service do not depend on the listener directly — as the existing chain does.

## 2. Choose the narrowest semantics

| Control | Effect | When |
|---|---|---|
| pause / resume | stops fetching, keeps partitions and group membership | default for operators |
| start / stop | changes container lifecycle, triggers a rebalance | only if requested |
| status | **actual** runtime state from the registry (`isRunning`, `isPauseRequested`, `isContainerPaused`), not the last requested state | always |
| lag | `ConsumerGroupMonitor` / `KafkaSandbox#getConsumerGroupMonitor` | observation only, not a health signal |
| errors | DLT count / last error | observation only |

Never expose offset reset/seek (`seekConsumerGroupOffsets`), topic deletion, arbitrary group changes or broker administration unless explicitly requested — and then behind an extra role and a confirmation step in the UI.

## 3. Implement as one vertical slice

- backend: status record in `dto/` (`XxxListenerStatus`), endpoints `GET /api/<listener>/status`, `POST /api/<listener>/pause|resume` with `@PreAuthorize` (`ROLE_SELECT` for read, `ROLE_UPDATE` for control), OpenAPI;
- frontend: `types/`, `services/`, page or card, menu entry under the `infra` group of `layouts/default.vue`, `fr_CA`/`en_CA` keys;
- UI state is always re-read from the backend after an action; failures shown with `useSnackbar`;
- tests: MVC test (T87xx band) for status, pause, resume, 401; listener test that a paused container stops consuming and resumes (imitate `T2200_KafkaManuel_UT_Tests`).

## 4. Verify

```text
./mvnw -Dtest='T87*_UT_Tests' test
cd src/frontend && npm run typecheck
```

Read `doc/fr/gouvernance_et_observabilite.md` for health, metrics, lag and operational boundaries.
