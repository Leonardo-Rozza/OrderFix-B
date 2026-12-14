# Module review: Presupuestos

## Objective

Leave repair budgets (workshop side and the customer's tracking page) correct, consistent and
self-explanatory. Second module of the module-by-module review, after Reparaciones/Clientes/Equipos.

## How it was tested

2026-12-14, local stack: backend `main` at `0f60ef6` against PostgreSQL 18 in Docker (`ordenfix-review-db`),
Vite dev on 5173, synthetic workshop "Taller T6", API calls plus the built-in browser.

## Module map

- Backend still uses the old layered layout (`controller/PresupuestoController`, `service/impl/PresupuestoService`,
  `service/dto/presupuesto/*`, `persistence/entity/{Presupuesto,ItemPresupuesto}`, enums, repository).
  CONVENTIONS lists it as pending for the feature-package move.
- States: stored PENDIENTE / APROBADO / RECHAZADO; VENCIDO is derived (pending and past `validoHasta`).
  Types ORIGINAL / ADICIONAL.
- Workshop endpoints under `/api/reparaciones/{id}/presupuestos` (create, list, aprobar, rechazar,
  represupuestar). Public endpoints under `/api/seguimiento/{codigo}` (view, aprobar, rechazar); the public
  path only accepts the latest budget (409 `PRESUPUESTO_DESACTUALIZADO`).
- Repair state side effects are best effort: create ORIGINAL → PRESUPUESTADO, create ADICIONAL →
  ESPERANDO_ADICIONAL, approve → EN_PROCESO, reject ORIGINAL → LISTO_SIN_REPARAR, reject ADICIONAL → EN_PROCESO.
- Frontend: `features/reparaciones/components/PresupuestosSection.tsx`, `components/PresupuestoFormModal.tsx`,
  `pages/SeguimientoPage.tsx`, queries/mutations under `api/`.

## Findings (hands-on, verified)

- F1 (high) The workshop can answer an older PENDIENTE budget. After "re-presupuestar" both stay pending.
  Reproduced: approve the old one (repair → EN_PROCESO), then the customer rejects the newer one from the
  tracking page and the repair jumps to LISTO_SIN_REPARAR while an approved budget exists. The public path
  only accepts the latest; the workshop path does not.
- F2 (high) Approving a budget does not touch the repair price. Repair #6 with an approved $100.000 budget
  shows "Precio estimado —", "Total $0" and "Pendiente de cobro $0". Repair #5 kept "precio estimado
  $35.000" next to a $30.000 budget. Lists and the dashboard show "Sin precio".
- F3 (medium) Out-of-range numbers return 409 "no son compatibles con los que ya existen" instead of a clear
  400: `cantidad` 1.000.000 × $99.999.999 overflows `total numeric(10,2)`; `validezDias` 2.000.000.000
  overflows the date. No upper bounds on `cantidad`, `validezDias` or item count.
- F4 (low) `calidad` is stored on MANO_DE_OBRA items (the DTO says repuestos only); the detail shows
  "Mano de obra · Alternativo".
- F5 (medium, UX) The customer's "Aprobar presupuesto" / "Rechazar" on the tracking page act on one click,
  with no confirmation and no hint of the consequence (rejecting returns the device unrepaired).
- F6 (low, UX) The new-budget form does not say what creating it does to the order state
  (→ Presupuestado / Esperando adicional), nor that a pending budget already exists.

## Decisions

- D1 (owner, 2026-12-14): approving a budget updates the repair price. ORIGINAL approved → `precioEstimado`
  = budget total. ADICIONAL approved → added to the current `precioEstimado` (null counts as 0). Rejecting
  does not touch the price. `precioFinal` stays manual (set at delivery, prefilled from the estimate).
- D2 (technical): only the latest budget of a repair can be answered, from the workshop and from the tracking
  page alike (409 `PRESUPUESTO_DESACTUALIZADO`). Older pending budgets show as "Reemplazado" in the UI; no new
  stored state, no migration.

## Tasks

- [x] T1 Owner decision on F2 (D1).
- [x] T2 Backend (commits c24e500, f5e9f37, 02c55f4, e33c0a2): only the latest budget can be answered from the
  workshop too, 409 `PRESUPUESTO_DESACTUALIZADO` (F1); approved budget sets `precioEstimado` per D1 (F2);
  bounds `cantidad` <= 9999, `validezDias` <= 365, items <= 50, total <= 99.999.999,99, all clean 400 (F3);
  `calidad` kept only on REPUESTO items (F4). Observed: RED on 11 of 14 new tests, then GREEN;
  `./mvnw clean verify -Pit-fast`: BUILD SUCCESS, 747 IT, 0 failures, 10 skipped. Tests in
  `flows/PresupuestoRevisionTests`; `PresupuestoFlowTests` updated (workshop now 409 on a replaced budget).
  Note: the clone endpoint still requires `items` in the body (`@NotEmpty`), so a body with only `validezDias` is a 400.
- [x] T3 Frontend (commits 92472df, 40a9cbe, 2e20230, 3478a0a, 90ce422): superseded pending budgets show
  "Reemplazado" without answer buttons, and a workshop 409 shows a toast and refetches (F1); the approve hint
  says what happens to the estimate (D1); the tracking page asks for confirmation and states the consequence
  (F5); the form explains the state change and warns when it replaces a pending budget, with zod bounds
  matching the backend (F6, F3). 90ce422: a budget change also refreshes the charges summary (it showed the
  old total until reload). Observed: RED then GREEN on the cache test; tsc 0, eslint 0, vitest 153 files /
  1586 passed, build OK; Docker e2e at 3478a0a 171 passed, 0 failed, 2 flaky (mobile-webkit kanban and
  navigation, unrelated); e2e not re-run after 90ce422 (cache invalidation and copy only).
  Browser at 1280px: "Reemplazado" row, approve hint, estimate updates to $52.000 on approval, tracking
  reject dialog copy, form hints.
- [x] T4 Checks done (above). Backend API re-check against local Postgres: old budget 409, latest approval
  sets the estimate to 35000, ADICIONAL 8000 brings it to 43000, `cantidad` 1e6 and total overflow give clean
  400s, `calidad` on MANO_DE_OBRA stored as null. Native review: backend slice (0f60ef6..34d1e3c, medium,
  364 lines) granted by the owner, one reliability lens, approved and acknowledged (lineage
  review-0c8e34f6c6ec52e1). Frontend slice assessed medium, under budget (374 lines), no review due.
  Push: pending the owner's go-ahead.

## Advisories (non-blocking, follow-ups)

- A1 (review R3-001, also seen by hand) FIXED. ADICIONAL approvals added to `precioEstimado` with no upper
  bound; past `numeric(10,2)` the approval answered a misleading 400 "Uno de los textos es demasiado largo"
  (observed RED). Now the new estimate is computed before any change and over 99.999.999,99 answers 400
  "Con este adicional el precio estimado supera el máximo permitido." from both answer paths; budget, estimate
  and repair state stay untouched.
- A2 (review R3-002) Concurrent double approval adding the ADICIONAL twice: refuted. Both answer paths lock
  the repair row (`findByIdAndTallerIdForUpdate`) before reading the budget, so approvals serialize and the
  second one sees APROBADO.
- A3 (review R3-003) DECIDED, kept as is (owner, 2026-12-14). Creating an ADICIONAL while the ORIGINAL is
  still pending replaces it ("Reemplazado"). The owner wants this: the workshop may send a budget, notice
  something was missing or find more work, and send another one that supersedes the first.
- A4 (review R3-004) FIXED. The bound tests now assert the constraint messages (they already held).
- A1/A4 checks: `PresupuestoRevisionTests` 15/0, `PresupuestoFlowTests` 12/0; `./mvnw clean verify -Pit-fast`
  BUILD SUCCESS, 2042 unit and 747 IT, 0 failures, 10 skipped. Frontend unchanged: its toast already shows
  the backend message.
- A5 FIXED (owner go-ahead 2026-12-14). The workshop list ordered by `createdAt` only, while "latest" used
  `createdAt DESC, id DESC`; on a timestamp tie the UI's first row was the oldest (observed RED). The list
  now uses the same order, so the first row is always the answerable one. Test
  `listPutsFirstTheBudgetThatCanBeAnsweredEvenOnATimestampTie`; `./mvnw clean verify -Pit-fast` BUILD
  SUCCESS, 2043 unit and 747 IT, 0 failures, 10 skipped. Not pushed yet (pushes go in batches).

## Checks

Backend `./mvnw clean verify -Pit-fast` (JDK 21). Frontend `tsc -b`, `eslint src`, unit, build,
`scripts/e2e-docker.sh`. TDD on: RED before each fix.

## Delivery

- 2026-12-14, pushed by Claude with the owner's go-ahead: backend `0f60ef6..1ad9728` (CI run 49343759673
  green), frontend `c678320..90ce422` (CI run 49343811924 green on attempt 2; attempt 1 failed on a flaky
  `RouteError.test.tsx`, unrelated to this branch). Railway and Vercel deployments succeeded; production
  `/actuator/health` UP. Not checked in production: screens behind login. E2E not re-run after 90ce422.
- Flaky test fixed on frontend branch `fix/route-error-flaky-test` (e69fcd7, test only: wait for the
  error screen's effect). Not pushed; goes with the next batch.

## Next step

Push with the next batch: backend A5 fix (this branch) and the frontend RouteError test fix. Next module:
Cobros.
