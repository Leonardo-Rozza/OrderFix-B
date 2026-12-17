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
- D2 (owner, 2026-12-17: "2 puede registrar pagos pero no ver la caja total aunque debería no? La del día?
  De última dejémoslo como una config tipo switch").
  - Employees (USER) can register a payment and see the price, the saldo and the cobros of the order
    they are charging.
  - They never see workshop-wide money: the money KPIs on Inicio, the caja of other days or ranges,
    the Excel export.
  - A workshop switch, "Los empleados pueden ver la caja del día", lets them see today's caja only.
    It is off by default and only an ADMIN can change it.

## Tasks

- [x] T0 Map both repos (two delegated read-only mappers).
- [x] T1 Backend: role-restricted money, new KPIs, fixes DB2–DB6 (TDD). Route: delegated writer
  (2+ non-trivial files). Commit `19b4921`.
  - V55 `talleres.empleados_ven_caja_del_dia` (default false), exposed in datos-cobro and perfil; only
    an ADMIN can change it.
  - `GET /api/caja`: USER gets 403 `CAJA_SOLO_ADMIN` with the switch off, and only today with it on
    (403 `CAJA_SOLO_DEL_DIA` for other ranges). Per-order cobros stay open to USER. Excel export was
    already ADMIN-only; a test now covers it.
  - Dashboard: one GROUP BY for the states; ready = COMPLETADO + LISTO_SIN_REPARAR; plan and limit
    from the entitlement (trial shows no limit) plus `cupoUsadoMes`; new `dinero` (null for USER),
    `taller` and `tecnicos`.
  - No state-history table exists, so `listosDemorados` and the ready part of `terminadasMes` use
    `updated_at`; an edit to a ready order resets its clock. `presupuestosEsperando` counts orders
    with a valid PENDIENTE presupuesto (expired ones excluded).
  - RED: `CajaAccesoTests` 3 failures + 1 error, `DashboardKpiTests` 4/4 failing. GREEN: 7/7 and 4/4,
    `DashboardKpiPostgresIT` 4/4, `PostgresMigrationIT` 8/8.
- [x] T2 Frontend: new Inicio layout per role, fixes (TDD). Route: delegated writer. Commits
  `c618b26`, `26d5df5` (frontend repo).
  - Inicio: Plata (admin only), Taller, Técnicos; every number names its period. USER sees no money
    on Inicio (recent orders drop price and payment chip).
  - Caja: hidden for USER with the switch off (direct URL shows the reason); today only with it on,
    no date picker. Admin switch in the datos de cobro form.
  - Hands-on polish (`26d5df5`): two KPI columns on phones; "Menos de 1 día" instead of "0 días";
    the caja scope note says "hoy" in today-only mode. RED 2 failing, GREEN 53/53.
  - Known gap: no "atrasadas" filter in the order list yet; the link opens the list view.
- [ ] T3 Full checks, e2e, review, deploy with the owner's go-ahead.
  - Backend `./mvnw clean verify -Pit-fast`: 2131 unit / 762 IT, 0 failures, 10 skipped.
  - Frontend: vitest 162 files / 1767 tests, tsc, eslint, build OK.
  - Full e2e: 172 passed, 1 failed + 2 flaky, all mobile-webkit; the failed
    `navigation-mobile.spec.ts` passes 3/3 alone (machine load). After the polish: dashboard-compact,
    mobile and pulido-inicio-clientes 60/60.
  - Hands-on (local stack): admin sees Plata, Taller and Técnicos with real numbers; a USER sees no
    money, no Cobros entry and gets the reason on `/caja`; with the switch on the USER sees only
    today's caja.
