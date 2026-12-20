# Courtesy PRO

## Objective
Let the owner grant PRO access to chosen workshops (own accounts, friendly
shops, beta testers) without a MercadoPago payment, with an end date.

## Problem
PRO access requires plan PRO + ACTIVA + a current MercadoPago binding with a
paid-through date (`SubscriptionEntitlementPolicy`). Setting `plan = 'PRO'` by
hand makes the workshop VENCIDA (read-only). The only workaround is a long
TRIAL, which shows "en prueba" and pushes the upgrade.

## Decisions
- Two nullable columns on `suscripciones` (V63): `cortesia_pro_hasta DATE`
  (last day included, Argentina time) and `cortesia_pro_motivo VARCHAR(200)`.
- Granted and revoked by SQL only (no admin UI): documented in `DEPLOY.md`.
- Courtesy is an OR on top of the stored subscription: while
  `cortesia_pro_hasta >= today`, an operational workshop gets PRO access and is
  writable, whatever its plan/estado. A closed/inactive workshop stays blocked.
- When it ends, the workshop falls back to whatever its stored subscription
  says. No data change at expiry.
- A paid MercadoPago subscription keeps working as today; courtesy never
  touches MP fields.
- The subscription response exposes `cortesiaProHasta` (null when none or
  expired). The plans screen shows "PRO de cortesía hasta {fecha}" and no
  payment prompt while it lasts. The reason is never sent to the client.

## Tasks
- [x] P1 Backend: V63, entitlement, response field, tests, docs (TDD). Commit dfaa80e.
- [x] P2 Frontend: plans screen and any PRO badge read `cortesiaProHasta` (TDD). Commit 4390bb8 (frontend repo).
- [x] P3 Checks: backend 2513 tests + PostgresMigrationIT + SuscripcionRestrictedWriteIT; frontend
      Vitest 1406+1307, tsc, eslint; full Docker e2e 254 passed + 3 webkit flaky (kanban,
      list-url-state, mobile identity; passed on retry, unrelated); local hands-on: /api/suscripcion
      returns PRO/ACTIVA/cortesiaProHasta, no motivo; /planes shows the courtesy date. Deployed 2026-12-20.

## Routes
- P1, P2: delegated writer (2+ non-trivial files per repo), sequential.

## TDD
On. Backend `./mvnw test` (H2) and `-Dtest='*IT'` (Testcontainers);
frontend Vitest.
