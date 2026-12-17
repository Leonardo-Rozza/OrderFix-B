# Module review: Dashboard (Inicio)

## Objective

Make Inicio show clear, concise and valuable information for running the workshop: money, orders and
their times, and technicians. Technicians must not see payments or cobros. Sixth module of the
module-by-module review.

Branches: `review/dashboard` in both repos, cut from main (backend adedef2, frontend cd35382).

TDD: on (project practice: RED, then GREEN). Runners: backend `./mvnw` (JDK 21), frontend `npx vitest`,
e2e through `scripts/e2e-docker.sh`.

## Module map

- **Backend:** `GET /api/dashboard` (`DashboardController`, `service/impl/DashboardService`,
  `DashboardResponseDto`). Authenticated only, with no role or plan gate.
- **Fields:**
  - `reparacionesPorEstado`: 12 counts, one query per state, all time.
  - `totalReparaciones`: all states, all time.
  - `reparacionesEsteMes`: rows created this Argentine month, any state.
  - `equiposListos`: COMPLETADO only.
  - `articulosStockBajo`.
  - `plan` and `estadoSuscripcion`: raw values.
  - `limiteReparacionesMes`: `plan == PRO ? null : 25`.
  - `ultimasReparaciones`: the top 5 by id, with total, cobrado, saldo and excedente.
  - The dashboard has no money KPIs of its own.
- **Caja:** `GET /api/caja` returns the cobros of a day or range, excluding annulled ones. It is gated
  by the COBROS plan feature, with no role check.
- **Cobros:** `POST /api/cobros`, `GET /api/cobros`, the digital summary and the receipt are open to USER.
  Annulment and delete are ADMIN only.
- **Frontend:** `pages/DashboardPage.tsx` and `components/DashboardRepairSummary.tsx`.
  - KPIs: Reparaciones activas (computed client-side), Equipos sin retirar, Reparaciones del mes,
    Clientes.
  - Also: a phase summary, "Ingresos recientes" (5 rows with PagoChip and price), and "Para revisar"
    (stock bajo, listos).
  - The only role difference is the Excel link.
  - The dashboard is invalidated by repair, cobro, repuesto and inventario mutations.

## Findings (from reading; to confirm hands-on)

- **DB1 (high, owner rule).** Technicians (USER) see money.
  - They see the price, cobrado and saldo of every order on Inicio.
  - They can read the caja and the cobros list, and register cobros.
- **DB2 (medium).** The plan and limit ignore the trial.
  - `plan == PRO` is used instead of the entitlement, so a TRIAL workshop can be shown the FREE 25
    limit.
  - `estadoSuscripcion` is raw.
- **DB3 (medium).** "Este mes" can disagree with the quota counter.
  - The quota counter uses the UTC month (`PlanLimitService`, `Clock.systemUTC()`), excludes garantía,
    and does not drop deleted orders.
  - The dashboard counts rows by Argentine month.
- **DB4 (medium).** "Equipos sin retirar" counts COMPLETADO only. LISTO_SIN_REPARAR is also waiting for
  pickup.
  - The KPI, its hint and the card use three wordings: "sin retirar", "listos para entregar", "listos
    para retirar".
- **DB5 (medium).** Periods are unclear.
  - "Total reparaciones" and the phases are all time, but the subtitle says "lo que pasa hoy".
  - Cancelled and garantía orders are inside totals without saying so.
- **DB6 (low).** About 20 queries per load (12 counts), with no `GROUP BY`.
- **DB7 (low).**
  - "Reparaciones activas" is computed in the client.
  - Recent rows are `div role=button` while sibling links are real links.
  - `staleTime` is 5 minutes with no refetch on focus.
- **DB8 (low).** `/api/caja` has no pagination. A wide `desde` loads every cobro.

## KPIs the data already supports (none exist today)

- **Money:**
  - Cobrado del mes: `cobros` with `anulado_at IS NULL` in the Argentine month.
  - Pendiente de cobro: the saldo of finished orders only (owner rule).
  - Ticket promedio.
- **Orders and times:**
  - Atrasadas: `fecha_estimada_entrega` is before today and the state is not closed.
  - Tiempo promedio de reparación: `fecha_entrega - fecha_ingreso`.
  - Listos hace N días sin retirar.
  - Presupuestos esperando respuesta.
- **Technicians:** open and finished orders per `tecnico_id`.

## Decisions

- D1 (owner, 2026-12-17: "Sisi todo lo anterior"). Inicio covers money, orders and times, and
  technicians, shown "clara, concisa y valiosa".
- D2 (owner, 2026-12-17). "Los del taller no pueden ver tema de pagos cobros etc, hay que
  restringirlo." Exact scope pending: whether a technician may still register a payment, and whether
  they see order prices.

## Tasks

- [x] T0 Map both repos (two delegated read-only mappers).
- [ ] T1 Backend: role-restricted money, new KPIs, fixes DB2–DB6 (TDD).
- [ ] T2 Frontend: new Inicio layout per role, fixes (TDD).
- [ ] T3 Full checks, e2e, review, deploy with the owner's go-ahead.
