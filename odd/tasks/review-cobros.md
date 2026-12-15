# Module review: Cobros

## Objective

Leave payments registered against a repair (cobros, the cash summary and the "Pendiente de cobro"
figures) correct, consistent with the repair price and self-explanatory. Third module of the
module-by-module review, after Reparaciones/Clientes/Equipos and Presupuestos.

## How it was tested

2026-12-14. Local stack: backend `review/cobros` (on top of `review/presupuestos`, c731483) against
PostgreSQL 18 in Docker (`ordenfix-review-db`), Vite dev on 5173. Synthetic workshop "Taller T6" (PRO).
Tested through API calls and the built-in browser. Repairs used: 5, 9, 11 and 12.

## Module map

- **Endpoints** under `/api/reparaciones/{id}`:
  - `POST /cobros`: register a cobro.
  - `GET /cobros`: returns total, cobrado, saldo, excedente, requiereRevision and pagado.
  - `POST /cobros/{id}/anulacion`: ADMIN only, motivo required.
  - `DELETE /cobros/{id}`: legacy alias; it annuls the cobro and is idempotent.
  - `GET /resumen-digital` and `GET /recibo`.
- **Cash summary:** `GET /api/caja?desde&hasta` totals the active cobros by payment method. Plan gate: COBROS (PRO).
- **Balance rules:**
  - total = (precioFinal ?? precioEstimado ?? 0) + repuestos; cobrado = sum of the active cobros.
  - saldo = max(0, total − cobrado); excedente = max(0, cobrado − total).
  - A new cobro above the saldo answers 409 `COBRO_SUPERA_SALDO`.
  - A price edit below cobrado answers 409 `TOTAL_MENOR_QUE_COBRADO`.
  - `operacionId` makes a retried cobro idempotent.
- **Cobros are never edited or hard-deleted**, only annulled with a motivo. A repair with any cobro
  cannot be deleted.
- **Frontend:**
  - `features/reparaciones/components/CobrosSection.tsx`, `components/CobroFormModal.tsx` (zod bounds
    match the backend), `components/CobroAnulacionModal.tsx` and `components/PagoChip.tsx`.
  - Mutations live in `api/mutations/cobros.mutations.ts`; after a cobro change `reconcileCobroChanged`
    refreshes the cached data.

## Findings (hands-on, verified)

- **C1 (high, introduced by Presupuestos D1).** Approving a budget whose total is below what was
  already charged creates an excedente without any warning.
  - Reproduced on repair 5: estimate $35.000, charged $35.000, then the $30.000 budget was approved.
    The new estimate is $30.000 and the order shows "Excedente a revisar $ 5.000" with "Hay un
    excedente histórico…".
  - A manual price edit to the same value is blocked with `TOTAL_MENOR_QUE_COBRADO`. Budget approval
    skips that rule, from the workshop and from the tracking page alike.
- **C2 (high).** A cancelled or abandoned order keeps its estimate as the amount owed and still
  accepts new cobros.
  - Reproduced on repair 12: estimate $20.000 with a $5.000 deposit, then cancelled. The order shows
    "Pendiente de cobro $ 12.000" and "Registrar cobro" is still enabled; another $3.000 cobro was
    accepted with 201.
  - The closed order's price can no longer be edited, so the pending amount can never be cleared.
  - The digital summary shows the workshop's payment details whenever saldo > 0, so it asks the
    customer to pay for a repair that was not done.
- **C3 (medium, likely).** The cash summary and cobro dates use the server clock (`LocalDate.now()`,
  `createdAt` as LocalDateTime), not the business zone. `BusinessCalendar` already exists for intake
  dates.
  - The Dockerfile sets no TZ (`eclipse-temurin:21-jre` defaults to UTC). Unless Railway sets one, a
    cobro after 21:00 Argentina time lands on the next day in the cash summary, and its date shows as
    the next day.
  - Not reproduced: the local server runs in the Argentina zone.
- **C4 (low).** Stale Javadoc on `ReparacionResponse.cobrado` says it is "0 en planes FREE", but the
  assembler does not gate it. `DashboardService` holds an unused `CobroRepository`.

## Decisions

- **D1 (owner, 2026-12-14): C1 stays allowed and is explained.**
  - Approving a budget below what was already charged is not blocked; the order shows the excedente
    for the workshop to resolve.
  - This matches the market: Syncro turns an overpayment into customer credit and refunds the rest,
    ServiceTitan refunds down payments on estimates, and Oracle Order Management refunds the
    difference. Blocking would also fail the customer's own approval from the tracking page.
  - The alert now says what happened and what to do: "Se cobraron $X más que el total actual.
    Devolvé la diferencia al cliente, anulá el cobro y registrá de nuevo el importe correcto." A
    non-admin is told to ask an administrator, because only an ADMIN can annul a cobro.

- **D2 (owner, 2026-12-14): C2 asks for a revision charge when the order is cancelled.**
  - When an order moves to CANCELADO, the app asks "¿Cuánto le cobrás por la revisión?". The amount
    becomes `precioFinal`; it can be 0 and is prefilled so the total equals what was already charged.
  - The pending amount is then 0, or whatever remains of the revision charge, and the old estimate
    stops being owed.
  - This matches the market's diagnostic or bench fee (RepairShopr, RepairDesk).
  - Scope note: ABANDONADO only follows COMPLETADO or LISTO_SIN_REPARAR, so the work was done and the
    debt is real. Superseded by D3 (the close confirms the final price).
  - Existing cancelled orders with no `precioFinal` are backfilled by a migration to "what was
    charged" (total = cobrado), so they stop showing a pending amount.

- **Review of db5b486** (lineage review-e432f13907c94155, approved and acknowledged) left one advisory,
  R3-backfill-parts-saldo. When repuestos exceed the active cobros, a cancelled order still shows a
  pending amount: precio_final is clamped to 0 and total = repuestos > cobrado. The same holds for a new
  cancellation with charge 0. The V50 comment ("pending amount is 0") is wrong in that case, and the
  IT only asserts precio_final. Product question for the owner: are repuestos charged on a cancelled
  order?

- **D3 (owner, 2026-12-14): every closing confirms the final price.** Delivering already does this and
  cancelling does since D2. Marking an order ABANDONADO now also requires `precioFinal` in the request.
  The UI prefills it from the order's origin:
  - From COMPLETADO (repaired, never picked up): the repair price, precioFinal ?? precioEstimado. The
    debt is real, and the workshop may keep the device until paid (right of retention).
  - From LISTO_SIN_REPARAR (not repaired, never picked up): max(0, cobrado − repuestos), the same as a
    cancellation.
  - Existing abandoned orders are not backfilled: their origin is not stored, and from COMPLETADO the
    debt is real.

- **D4 (owner, 2026-12-14): a cancelled order owes only the revision charge.** Its total is precioFinal
  (the revision charge), and repuestos are not added. Owner: "al cancelar solo se cuenta el cargo por
  revisión". To charge a special-order part, the shop adds it into the revision charge. The cancel prefill
  becomes what was already charged, and V50 (not deployed yet) is rewritten to precio_final = active
  cobros. This resolves R3-backfill-parts-saldo. Stock return on cancel is left for the Inventario review.
  Evidence: Samsung AR charges a flat, non-refundable diagnosis fee without parts
  (https://www.samsung.com/ar/offer/repair-service-legals). RepairDesk users ask that cancelled or removed
  special-order parts leave the invoice
  (https://help.repairdesk.co/forums/284887-general/suggestions/41575681-when-a-special-part-is-rma-or-removed-from-a-job).

- **Review of b09a229** (lineage review-b43a5567db0fff0f, approved and acknowledged) left two advisories,
  both fixed in a75e2d8:
  - R3-put-cancel-error-order: a PUT to CANCELADO without a charge answered TOTAL_MENOR_QUE_COBRADO when
    more had been collected than the estimate. The state rules now run before the projected-total
    check. RED, then GREEN.
  - R3-resumen-cancelado-untested: a new test pins the resumen digital of a cancelled order (no items,
    manoDeObra = charge, totalRepuestos 0).
  - `./mvnw clean verify -Pit-fast` BUILD SUCCESS: 2065 unit and 748 IT, 0 failures, 10 skipped.

- **Review of a75e2d8** (lineage review-823a37e9730df1ab, approved and acknowledged) left
  R3-cancelled-priced-parts-excedente, fixed in 93fc825.
  - Problem: cancelled orders that already had a precio_final and repuestos would lose the parts from
    their total and show a phantom excedente.
  - Fix: V50 now also sets their charge to GREATEST(precio_final, LEAST(active cobros, precio_final +
    repuestos)). Paid parts move into the charge, unpaid parts are forgiven, and a real overpayment
    keeps its size.
  - Evidence: the IT went RED, then GREEN. `./mvnw clean verify -Pit-fast` BUILD SUCCESS, 2065 unit and
    748 IT, 0 failures, 10 skipped.

- **Review of 93fc825** (lineage review-7c2df9494f429878, approved and acknowledged) suggested
  R3-stored-price-not-enough-untested. Covered in 97c7df5: a stored precioFinal does not close an order; the
  close must confirm it (409 PRECIO_FINAL_REQUERIDO). The test passes, and a deliberate mutant that falls
  back to the stored price fails it (1 of 9).

- **Review of 97c7df5** (lineage review-1d09cc148a1a8bfb, approved and acknowledged) suggested
  R3-v50-parts-formula-parity. Checked and no change needed.
  - `repuestos.precio` is NOT NULL (V1), and `cantidad` is NOT NULL DEFAULT 1 (V9).
  - `GREATEST(1, cantidad)` equals Java's `Math.max(1, cantidad)` for every integer, including legacy 0 or
    negative rows that predate the NOT VALID check from V21. The SQL and Java parts totals therefore
    cannot diverge.

- **Review of 7c581b1** (lineage review-f6088fb9946f715d, four lenses, approved and acknowledged):
  - R4-close-contract-deploy-window: handled in the push order (see Next step).
  - R2-cancelled-total-rule-duplicated: fixed in 3454de6 (full verify: 2072 unit and 748 IT, 0 failures). `Reparacion.cobraRepuestos(estado)`,
    `calcularManoDeObra()` and `calcularTotalEn(estado, manoDeObra)` are the single source of the rule,
    used by the total, both projected-total checks and the resumen digital.
  - R2-resumen-cancelled-indirection: fixed with the same helpers (an empty list, and an explicit
    mano de obra).
  - R2-stale-next-step: fixed.
- **Review of 3454de6** (lineage review-f414061551e3553d, four lenses, approved and acknowledged) left two
  style suggestions, accepted without change:
  - R2-projected-labor-rule-not-shared: the projected labor on PUT is precioFinal ?? precioEstimado. It
    is correct for CANCELADO because the explicit-price guard runs first, and
    `fullEditWithoutChargeAsksForTheChargeEvenWhenMoreWasCollectedThanTheEstimate` pins that order.
  - R2-resumen-parts-predicate-repeated: cosmetic.
- **T4 checks (2026-12-14)**
  - Backend: `./mvnw clean verify -Pit-fast` BUILD SUCCESS, 2072 unit and 748 IT, 0 failures.
  - Frontend: tsc, eslint, vitest (154 files / 1621 passed) and build all OK.
  - First e2e run: 4 failures, all the excedente test still expecting the old "excedente histórico"
    copy (changed by C1). Fixed in frontend 0a6f7ef.
  - Full e2e rerun: exit 0, 170 passed, 3 flaky on mobile-webkit (they passed on retry; kanban,
    list-url-state and navigation-mobile, unrelated to Cobros).

## Checked and correct

- A cobro on an order with no price gets 409 `COBRO_SUPERA_SALDO`. A deposit on an order with an
  estimate (INGRESADO) is accepted.
- Delivering with a final price below what was charged is blocked with a clear message ("Anulá o
  corregí primero los cobros correspondientes.").
- Delivering with a pending balance is allowed by design: the "Pendiente de cobro" chip shows on
  ENTREGADO (T6 decision).
- Monto validation: zod 4 `multipleOf(0.01)` accepts 0.07, 1.1, 19.99 and 0.29, and rejects 10.005.
  The bounds match the backend (`@Digits(8,2)`, NUMERIC(10,2)).
- Excedente guard in the UI: the register button is replaced by "Revisá el excedente antes de
  registrar otro cobro". The annul button shows only for ADMIN.

## Tasks

- [x] T1 Owner decisions: C1 (D1) and C2 (D2).
- [x] T2a Backend D2 (db5b486, delegated writer: service, migration and tests).
  - PATCH `/estado` and PUT to CANCELADO require `precioFinal` in the request; without it they answer
    409 `PRECIO_FINAL_REQUERIDO` "Para cancelar la orden indicá cuánto le cobrás por la revisión (puede
    ser 0).". `TOTAL_MENOR_QUE_COBRADO` still applies, and CANCELADO→CANCELADO stays a no-op.
  - No other code path sets CANCELADO.
  - V50 backfills cancelled orders with no `precio_final` to GREATEST(active cobros − repuestos, 0).
  - Observed: RED 2 of 8 new flow tests failed (the other 6 described rules that already held), then
    GREEN 8/0; backfill IT 1/0; `./mvnw clean verify -Pit-fast` BUILD SUCCESS, 2051 unit and 748 IT,
    0 failures, 10 skipped.
  - Locally, V50 turned repair 12 from "Pendiente $ 12.000" into total $ 8.000 (equal to cobrado),
    saldo 0, and repair 11 into precioFinal 0, saldo 0.
- [x] T2c Backend D4 (b09a229, delegated writer).
  - `Reparacion.calcularTotal()`: a CANCELADO order's total is precioFinal only.
  - The projected-total check when cancelling uses the charge alone.
  - The resumen digital of a cancelled order lists no repuestos; manoDeObra is the charge.
  - V50 rewritten in place (never deployed): precio_final = active cobros. Its IT asserts total = cobrado.
  - 4 new flow tests (RED 3 failed, then GREEN). One existing test that measured the total before
    closing was adjusted.
  - `./mvnw clean verify -Pit-fast` BUILD SUCCESS: 2063 unit and 748 IT, 0 failures, 10 skipped.
- [x] T3d Frontend D4 (4dd686f, delegated writer plus one inline tweak).
  - The cancel prefill is now cobrado, with the help text "Si encargaste un repuesto y lo cobrás,
    sumalo acá.".
  - The detail page notes "No se cobran: la orden se canceló." under the repuestos.
  - The resumen digital labels the charge "Cargo por revisión" instead of "Mano de obra" (RED, then
    GREEN).
  - tsc 0, eslint 0, vitest 154 files / 1621 passed, build OK.
  - Browser: repair 10 had a repuesto of 15000 and a deposit of 5000. The cancel prefill was $ 5.000.
    After cancelling: total 5000, cobrado 5000, pendiente 0, the note shown, and the resumen
    consistent.
- [x] T2b Backend D3 (4f4c987, delegated writer).
  - `requirePrecioFinalExplicitoParaCerrar` covers CANCELADO and ABANDONADO, each with its own message.
    ENTREGADO is unchanged.
  - New `AbandonoPrecioFinalTests`: RED 3 of 8 failed, then GREEN 8/0.
  - `./mvnw clean verify -Pit-fast` BUILD SUCCESS, 2059 unit and 748 IT, 0 failures, 10 skipped.
- [x] T3c Frontend D3 (913f137, delegated writer).
  - From COMPLETADO the modal asks "Precio final", prefilled with precioFinal ?? precioEstimado and
    helped by "Lo que el cliente debe por la reparación. Si vuelve, se lo cobrás.".
  - From LISTO_SIN_REPARAR it asks "Cargo por revisión", as when cancelling.
  - Buttons: "Marcar como abandonada" and "Volver". The edit form no longer offers Abandonado.
  - RED 13 failed, then GREEN; tsc 0, eslint 0, vitest 153 files / 1616 passed, build OK.
  - Browser: repair 9 (COMPLETADO, 43000 charged) prefilled $ 43.000 and became ABANDONADO with saldo
    0. Repair 6 (LISTO_SIN_REPARAR) showed "Cargo por revisión" $ 0; it was not confirmed.
- [x] T3b Frontend D2 (aa8df77, delegated writer plus one inline tweak).
  - `CambioEstadoModal` shows the required "Cargo por revisión" field only for Cancelado. It is
    prefilled with max(0, cobrado − repuestos) and adds "Ya cobraste $ X." when something was charged.
    The submit button reads "Cancelar orden" and the close button "Volver".
  - The detail page's "Cancelar orden" opens that modal; the old confirm dialog is gone. Board and list
    use the same modal. The edit form no longer offers Cancelado.
  - The `PRECIO_FINAL_REQUERIDO` text now covers both delivering and cancelling.
  - Observed: RED 16 failed, then GREEN; tsc 0, eslint 0, vitest 153 files / 1606 passed, build OK.
  - Browser, repair 13 (estimate 20000, deposit 5000): the field prefilled $ 5.000; cancelling with
    $ 8.000 left total 8000, cobrado 5000, pending 3000, with "Registrar cobro" enabled.
- [x] T3a Frontend C1 copy (frontend `review/cobros` 2582277, inline: one component plus its page test).
  Observed: RED 2 failed, then GREEN 26/26; tsc 0, eslint 0, vitest 153 files / 1587 passed, build OK.
  Seen in the browser on repair 5. Assessed medium, under budget (40 lines), no review due.
- [x] T2 Backend fixes per the decisions, plus C3 and C4 (902dd1c, inline). Full verify BUILD SUCCESS: 2071 unit and 748 IT, 0 failures, 10 skipped.
  - C3: `BusinessCalendar.inicioDelDia` gives the business day start in the zone the audit timestamps
    are written in (JVM default).
  - C3 call sites now on business days instead of `LocalDate.now()`: the cash summary (default dates
    and window), the dashboard "este mes", warranty in force (`isGarantiaVigente(hoy)` via the
    assembler) and the export file name.
  - Tests: `CobroServiceCajaTests`, `DashboardServiceMesTests`, `GarantiaVigenteSegunCalendarioTests`
    and a new `BusinessCalendarTest` case. RED was a compile failure; GREEN after the change.
  - C4: stale Javadoc fixed, and the unused `CobroRepository` dropped from `DashboardService`.
  - Still open, outside Cobros:
    - Production confirmed in UTC (owner, 2026-12-14): a cobro at 21:41 on 14 Dec showed "15 de dic".
      Fixed in 7c581b1: the Dockerfile sets `ENV TZ` and `-Duser.timezone=America/Argentina/Buenos_Aires`,
      the same zone local dev runs in.
      - Checked in the eclipse-temurin:21-jre image: user.timezone is Buenos Aires and `date` reports -03.
      - `DeploymentPackagingTest.runsTheJvmInTheBusinessTimeZone`: RED without the change, then GREEN.
      - The owner says production data is test data, so stored UTC timestamps are not migrated.
    - Review of 902dd1c (lineage review-26e526a50809040e, approved and acknowledged) suggested
      R3-export-filename-business-day-untested. Accepted without a test: the file name is cosmetic, and
      with the JVM in the business zone it matches the business day anyway.
    - `PlanLimitService` and `SuscripcionService` key the FREE monthly quota with
      `YearMonth.now(Clock.systemUTC())`, so the month rolls at 21:00 in Argentina. Deferred to the
      plans module review.
- [ ] T3 Frontend follow-ups per the decisions.
- [ ] T4 Full checks in both repos, native review where due, batch push.

## Checks

Backend `./mvnw clean verify -Pit-fast` (JDK 21). Frontend `tsc -b`, `eslint src`, unit tests, build,
`scripts/e2e-docker.sh`. TDD on: RED before each fix.

## Next step

T4: full checks in both repos and the e2e suite via Docker, then the batch push with the owner's
go-ahead. Push order matters (review R4-close-contract-deploy-window):
1. Frontend first. The new UI always sends precioFinal on cancel and abandon, and the old backend
   accepts it.
2. Then the backend. The old UI cannot satisfy the new PRECIO_FINAL_REQUERIDO rule.
