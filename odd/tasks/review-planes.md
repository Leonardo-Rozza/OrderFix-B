# Module review: Planes y suscripción

## Objective

Make plans, trial, quota and subscription correct and clear: Argentine dates everywhere, no free PRO
after the trial ends, clear messages for every blocked action and role, and a sane downgrade.

Branches: `review/planes` in both repos, cut from `review/dashboard` (not merged yet).

## Module map (two delegated read-only mappers, 2026-12-17)

Backend (`src/main/java/.../mvgrreparacionesbackend`):
- `PlanType` FREE/PRO; TRIAL is an `EstadoSuscripcion` (TRIAL, ACTIVA, VENCIDA, CANCELADA).
- `PlanFeature` INVENTARIO, COBROS, EMPLEADOS_MULTIPLES. PRO or trial gets all three, FREE none.
- `SubscriptionEntitlementPolicy.resolve`: TRIAL → PRO access without looking at `fechaFinTrial`;
  PRO only while `now < proPaidThrough`.
- Trial: 14 days (`plan.trial-dias`), created at registration with `LocalDate.now(clock)` (UTC).
  Closed by `SuscripcionScheduler.cerrarTrialsVencidos` (cron 03:00, UTC dates).
- Quota: `PlanLimitService.registrarUsoReparacion`, counter `consumoMes`/`reparacionesMes` keyed by
  `YearMonth.now(Clock.systemUTC())`; 25 per month for FREE; warranty claims do not count.
- Endpoints: `GET /api/suscripcion` (any role), `POST /api/pagos/suscripcion` and `/cancelar`
  (ADMIN), `POST /api/pagos/webhook` (public, signed, inbox with dedupe and retries).
- Cobro `created_at` uses the JVM zone, Argentine in production since `7c581b1`.

Frontend (`src/`): `PlanesPage.tsx` (comparison, status banner, quota bar, contract and cancel),
`SuscripcionResultadoPage.tsx` (MercadoPago return, polls 60 s), `FeatureLocked.tsx` (Inventario and
Cobros), `UsuariosPage.tsx` (employee gating), `LimitePlanModal.tsx` (any 402), `AccountMenu.tsx`.

## Findings

Backend:
- PL1 The FREE quota month is the UTC month (`PlanLimitService:102`, `SuscripcionService:44`,
  `DashboardService:101`). From 21:00 on the last day of an Argentine month the counter already
  resets.
- PL2 The Dashboard mixes months: "reparaciones este mes" is Argentine, the quota is UTC.
- PL3 A trial past `fechaFinTrial` keeps PRO until the 03:00 cron runs (up to a day more); the day is
  compared in UTC. PL4: if the server is down at 03:00 the trial stays open one more day.
- PL5 Downgrade to FREE does nothing to the data: extra employees keep logging in; inventory and
  cobros answer 402 even to read the workshop's own data.
- PL6 Feature and employee gating 402s carry no `code`; only quota errors do.
- PL7 Capabilities are computed in two places (`PlanFeatureService.capacidades`,
  `SuscripcionService.capabilities`).
- PL9 `proPaidThrough = approvedAt + 1 month` and `proximoCobro` are UTC dates; the shown date can be
  one day ahead.
- PL8 (accepted): employees can read `/api/suscripcion`, with a test that covers it on purpose.
- PL10 Webhook: idempotent, protected against late events. No issue found in the read parts.

Frontend:
- PF1 No trial end date or days left anywhere; `fechaFinTrial` is unused.
- PF2 `FeatureLocked` offers "Ver planes PRO" to employees, who cannot contract.
- PF3 `UsuariosPage` uses `<a href="/planes">` (full reload) instead of `Link`.
- PF4 "¿Deseas continuar?" breaks voseo.
- PF5 "Cancelar PRO" is ambiguous: it cancels the renewal and keeps the paid month.
- PF6 Every 402 opens "Llegaste al límite", even for an expired subscription.
- PF7 During the trial the FREE card says "Prueba PRO" and PRO still says "RECOMENDADO".
- PF8 Dates shown in UTC with seconds.
- PF9 Disabled "Contratar PRO" without a visible reason (no `BotonConMotivo`).
- PF10 No quota warning before creating a repair; the user learns on the 402.
- PF11 `initPoint` is not checked before redirecting.
- PF12 The payment-return page does not say what to do if MercadoPago charged but PRO is not active.
- Copy: "Plan FREE vencido" mixes languages; "FREE" and "Gratis" alternate; emoji in "¡Ya sos PRO!".

## Decisions

- D1 (owner, 2026-12-17: "1"). Back on FREE the workshop keeps read-only access to its inventory and
  cobros history: it can see them but not create or edit until it goes back to PRO.
- D2 (owner, 2026-12-17: "1"). Back on FREE only the workshop owner (titular) can sign in. Other
  users are kept, not deleted, and see "Tu taller volvió al plan gratis. Pedile al titular que active
  PRO."; they get back in as soon as the workshop has PRO again.

## Tasks

- [x] T0 Map both repos (two delegated read-only mappers).
- [x] T1 Backend (TDD). Route: delegated writer. Commit `6aa0f41`.
  - `BusinessCalendar` for the quota month (PlanLimitService, SuscripcionService, DashboardService),
    trial dates, the trial cron and the shown `proximoCobro`. A trial past `fechaFinTrial` (Argentine
    date) resolves to FREE at once, without waiting for the 03:00 cron.
  - 402 codes `FUNCION_PRO` and `EMPLEADOS_PLAN_FREE`; one capabilities source.
  - D1: inventory and cobros reads allowed on FREE, writes 402 `FUNCION_PRO`.
  - D2: `TitularAccessGuard` returns 403 `PLAN_FREE_SOLO_TITULAR` at login, refresh and on every
    authenticated request for non-ADMIN users without PRO access. The titular is the ADMIN (V26
    allows one ADMIN per workshop and the role cannot change), so no new column. Leaving the
    workshop (`/api/cuenta/baja-acceso`) stays allowed.
  - `/api/suscripcion` adds `diasRestantesPrueba` and `soloLectura`. Both repair creation paths are
    transactional, so a failed creation does not consume quota.
  - RED observed for PlanSoloLecturaTests, PlanSoloTitularTests, PlanTrialYSuscripcionTests; unit
    tests for the month boundary and the scheduler were written after the code (no RED).
- [x] T2 Frontend (TDD). Route: delegated writers. Commits `712a6f1`, `a5ebd9c`, `241bbef`.
  - Inventory, Caja and order Cobros read-only with a banner and disabled actions with a short
    reason; 403 titular notice on the login page; 402 handled per code with role-aware CTAs.
  - PlanesPage: trial days and end date, the free card shows the free plan as it stays after the
    trial, "Cancelar renovación", local dates, "$ 24.900 por mes", disabled contract button with
    one reason, https or same-origin checkout link only, payment-return guidance.
  - Quota warning in the repair form at 5 or fewer, disabled create at 0 (warranty claims excluded).
  - The free limit shown during the trial is the constant 25 (`LIMITE_REPARACIONES_FREE`), because
    the API sends no limit during the trial. If the backend limit changes, change both.
- [ ] T3 Full checks, e2e, review, deploy with the owner's go-ahead.
  - Backend `./mvnw clean verify -Pit-fast`: 2156 unit / 762 IT, 0 failures, 10 skipped.
  - Frontend: vitest 168 files / 1861 tests, tsc, eslint, build OK.
  - Full e2e: 171 passed, 2 failed (spec issues, fixed in `a5ebd9c`), 2 flaky on mobile-webkit.
    After the fixes: gating, planes, auth and inventario specs 13/13.
  - Hands-on (local stack): employee blocked at login and with an open session after the trial ends,
    with the message; titular sees inventory read-only; trial view shows days left and end date.
  - Gentle AI review pending: its reviewer needs `claude auth login` on the owner's machine.
