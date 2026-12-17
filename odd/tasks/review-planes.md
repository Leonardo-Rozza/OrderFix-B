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

- D1 (pending): what a workshop keeps when it goes back to FREE.

## Tasks

- [x] T0 Map both repos (two delegated read-only mappers).
- [ ] T1 Backend (TDD): Argentine dates for quota, trial and paid term (PL1–PL4, PL9); error codes
  for gating (PL6); one capabilities source (PL7); downgrade per D1 (PL5).
- [ ] T2 Frontend (TDD): trial end date and days left, role-aware locked screens, 402 by code,
  clear cancel wording, local dates, quota warning, copy (PF1–PF12).
- [ ] T3 Full checks, e2e, review, deploy with the owner's go-ahead.
