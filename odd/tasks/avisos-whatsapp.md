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

- [ ] A1 Backend: V61, notices, pending list, reminder message, dashboard count, email worker, export/erasure coverage.
- [ ] A2 Frontend: page, Inicio strip, toolbar entry, repair detail.
- [ ] A3 Parent review, full checks in both repos, hands-on on the local stack, screenshots.
- [ ] A4 Deploy, backend first. Needs the owner's go-ahead.
