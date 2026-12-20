# Customer notices over WhatsApp, stage 1: who still has to be told

Owner's go-ahead 2026-12-19: "Dale arranca con la etapa uno". Branch `feat/avisos-whatsapp` in both repos.
Stage 2 (automatic sending through Meta, PRO) is out of scope and not authorized.

## Problem

"Avisar al cliente" opens WhatsApp with the message ready, but the app does not record it. Nobody can see which
customers were never told that their device is ready, that a budget waits for an answer, or who never came back.

## Outcome

A list of customers to notify, one tap to open WhatsApp and record it, an undo, and a pickup reminder.

## Rules (binding)

- A repair needs a notice in `PRESUPUESTADO`, `ESPERANDO_ADICIONAL`, `COMPLETADO` and `LISTO_SIN_REPARAR`.
- `SIN_AVISAR`: no notice since the repair entered its current state. A new budget on a repair already waiting
  for the answer restarts the wait: the customer has not seen that one.
- `RECORDAR_RETIRO`: ready state (`COMPLETADO`, `LISTO_SIN_REPARAR`) whose last notice is 7 or more business-calendar
  days old. Same constant as the dashboard's "demorado" (`DIAS_DEMORA`). Recording the reminder restarts the 7 days.
- The ready email counts as a notice once it was sent, so nobody is told twice.
- The app opens WhatsApp but cannot know whether the message was sent: say so, and let the user undo.
- Every employee can see and record notices. Nothing about money goes in the list. Same on FREE and PRO.
- Notices live in their own table: touching `reparaciones` would move `updated_at`.

## Contract

- V61: `reparaciones.estado_desde TIMESTAMP` (backfill `COALESCE(updated_at, created_at)`), maintained by the entity
  when the state really changes; table `reparacion_avisos` (id, taller_id, reparacion_id, estado, canal, usuario_id
  nullable, created_at), FK `(reparacion_id, taller_id)` to `reparaciones` ON DELETE CASCADE. Backfill one `EMAIL`
  row per ready email already sent. `canal`: `WHATSAPP` | `MANUAL` | `EMAIL`.
- `GET /api/reparaciones/avisos-pendientes?page&size`: page of `{ reparacionId, numeroOrden, cliente, telefono,
  equipo, estado, motivo, desde, ultimoAviso }`, oldest wait first. `telefono` null when missing; `desde` is
  `estado_desde`; `ultimoAviso` is a date-time or null.
- `POST /api/reparaciones/{id}/avisos` body `{ "canal": "WHATSAPP" | "MANUAL" }` → 201 `{ aviso: { id, estado, canal,
  fecha, usuario }, whatsapp: { url, telefono, mensaje, linkSeguimiento } | null }`. One call records the notice and
  builds the message, so both refer to the same state. `WHATSAPP` without a phone → 409 `CLIENTE_SIN_TELEFONO`.
  `EMAIL` from a client → 400. The message is the pickup reminder when the motive is `RECORDAR_RETIRO`.
- `DELETE /api/reparaciones/{id}/avisos/{avisoId}` → 204. Not for `EMAIL` (409 `AVISO_NO_REVERSIBLE`).
- `GET /api/reparaciones/{id}` gains `ultimoAviso: { id, estado, canal, fecha, usuario } | null`, for the current state.
- `GET /api/dashboard` gains `taller.avisosPendientes` (count of the same list).
- `GET /api/reparaciones/{id}/whatsapp` stays as is for pages already open.

## Screens

- `/reparaciones/por-avisar`, "Clientes por avisar": per row the order, customer, device, state, how long it has been
  waiting and the reason; "Avisar por WhatsApp" and "Ya le avisé". Without a phone, WhatsApp is disabled with the
  reason visible and "Ya le avisé" stays. After recording, a visible notice with "Deshacer".
- Inicio: a strip with the count and a link, only when there is someone to notify.
- Reparaciones toolbar: "Por avisar" with the count.
- Repair detail: "Avisar al cliente" records the notice and shows when, how and by whom, with "Deshacer".

## Tasks

TDD on (JUnit via `./mvnw`, Vitest). Route: one delegated writer per repo (2+ non-trivial files each).

- [x] A1 Backend: V61, notices, pending list, reminder message, dashboard count, email worker, export/erasure coverage.
  Commits `1a7331b`, `f2e9c07`, `c644ec1`, `64de135`, `50cecd6`, `55afb0a`.
- [x] A2 Frontend: page, Inicio strip, toolbar entry, repair detail.
  Commits `1a88588`, `cfe36db`, `d9b7a89`, `ac2fc3e`, `cd6b67a`, `3133af4`, `e9fa479` (test only).
- [x] A3 Parent review, full checks in both repos, hands-on on the local stack, screenshots.
- [x] A4 Deploy, backend first. Owner's go-ahead 2026-12-20: "Genial si, dale subilo".
  Backend `main` a77c573 (Railway success, health UP), then frontend `main` e9fa479 (Vercel success, new screen in the
  live files). Screens behind login were not checked in production.

## Evidence (2026-12-19)

- Backend `55afb0a`: `./mvnw clean verify -Pit-fast` BUILD SUCCESS, 2429 tests + 804 ITs, 0 failures, 10 skipped.
- Frontend `3133af4`: 2404 unit tests, tsc and eslint clean; `scripts/e2e-docker.sh`: 216 passed, 2 flaky.
  Both flaky tests are old ones in WebKit (`kanban.mobile:27`, `navigation-mobile:84`) that hit the 5 s wait while the
  whole WebKit group starts. Repeated 5 times each without retries: 10/10. The same group without retries on the
  published `0ec4f6d` also times out (2 other tests), so it is the runner's load and not this change.
- That comparison showed a real defect in a new test: it compared 43.99999 px with 44 without rounding. Fixed in
  `e9fa479`; the new tests repeated 5 times in the 4 mobile projects without retries: 80/80.
- Hands-on: V60 to V61 on a database with data (`estado_desde` equals `updated_at` for the existing repairs), the
  waiting states except `ESPERANDO_ADICIONAL`, reminder, new budget restarting the wait, undo, missing phone,
  employee, light at 320/390 and dark at 1280.
- Review fixes: a second notice before the seven days used the reminder wording; each row said the same wait twice.
- The Gentle AI review stays off in both clones by the owner's choice. The Engram mirror is pending: tools unavailable.

## Next step

None in stage 1. The owner marks once, with "Ya le avisé", the repairs that were already waiting at the deploy.
Stage 2 (automatic sending through Meta) needs its own go-ahead.
