# ZIP export: run on demand and enable it

## Objective
Let the workshop owner download the ZIP backup in production without keeping the Railway service awake.

## Problem
The ZIP worker is off in production and, when on, polls PostgreSQL every 60 seconds. Railway only sleeps a service without outbound traffic, so enabling it as it was would keep the backend running (and billed) all day.

## Scope
- The worker runs when a request is committed, retries while work is pending, and wakes once for the next expiry. With no jobs it does nothing.
- One pass 60 seconds after start still recovers interrupted jobs and purges expired files.
- `/cuenta/exportacion` layout (frontend repo, `odd/tasks/public-site.md`, P7).

Out of scope: file format, limits, encryption. The global limit of four live exports counts READY files; review it before the launch.

## Tasks
- [x] Z1 On-demand worker, tests and `docs/operations/exports.md` (inline: one non-trivial file plus its hook).
- [x] Z2 Local run from the API and from the redesigned screen with the example workshop: request, wait, download, open the ZIP.
- [ ] Z3 Owner: set the four Railway variables. Then check a real ZIP in production (done, confirmed by the owner on 2026-12-22) and that the service still sleeps (pending).

## Checks
TDD on; runner `./mvnw test` (H2) and the export ITs with Testcontainers.

## Evidence (2026-12-21)
- Z1 `f9aed47`. RED: 6 failures against stubs (4 worker, 2 service). GREEN: 228 export tests including PostgreSQL ITs with one failure caused by the test itself (a timed Mockito verification on the synchronized `runNext` blocked the worker); fixed, then `ExportJobConfigurationTest` passed. Full `./mvnw test`: 2518 passed.
- Z2 API: READY 0.7 s after the request; the 10.6 KB ZIP opened with no damaged entry, 43 repairs and 14 customers.
- Idle database traffic: only Hikari's existing 60 s keepalive. The export worker added no query.
- Not measured: memory in the Railway container with a large workshop.

## Next step
Z3 after the owner approves publishing.
