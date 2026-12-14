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
- [ ] T3 Frontend: confirm step with the consequence on the tracking page (F5); state hint in the form (F6);
  hide answer buttons on superseded budgets; price display from T1.
- [ ] T4 Full checks in both repos, native review where due, hand off for push.

## Checks

Backend `./mvnw clean verify -Pit-fast` (JDK 21). Frontend `tsc -b`, `eslint src`, unit, build,
`scripts/e2e-docker.sh`. TDD on: RED before each fix.

## Next step

T2 (backend) and T3 (frontend) on branch `review/presupuestos` in each repo.
