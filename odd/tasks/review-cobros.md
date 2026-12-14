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

- [ ] T1 Owner decisions on C1 and C2.
- [ ] T2 Backend fixes per the decisions, plus C3 and C4.
- [ ] T3 Frontend follow-ups per the decisions.
- [ ] T4 Full checks in both repos, native review where due, batch push.

## Checks

Backend `./mvnw clean verify -Pit-fast` (JDK 21). Frontend `tsc -b`, `eslint src`, unit tests, build,
`scripts/e2e-docker.sh`. TDD on: RED before each fix.

## Next step

Owner decision on C1, then C2.
