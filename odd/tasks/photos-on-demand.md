# Private photos ready for production

## Objective
Let private repair photos be enabled in production, and tested by the owner, without keeping an idle Railway service awake.

## Problem and why
The cleanup queries the database every 60 seconds. Any outbound traffic, the private network included, stops Railway from sleeping the service, and sleeping is what keeps the bill low until launch. The ZIP worker had the same problem and now runs on demand.

## Scope
- On-demand cleanup, sharing the scheduling code with the export worker.
- Local run with real browser uploads.
- Activation steps for the owner.
- Out of scope: retention period, provider change, legacy photo URLs.

## Design
- One shared scheduler keeps a single planned pass, the earliest asked for, with a startup pass after 60 s that recovers what a restart or a sleep interrupted.
- The next pass is planned from the data: the earliest intention expiry, lease end or retention end. Nothing pending means no plan.
- A pass that leaves work it could not clean backs off (1 min, doubling, up to 6 h), so a provider outage neither loses the object identity nor keeps the service awake.
- Creating an intention plans a pass for its expiry; a deletion that fails remotely plans one in 60 s.

## Tasks
- [x] F1 On-demand cleanup and shared scheduler (delegated: 2+ non-trivial files).
  - Commits: `ad1d95a` (shared `OnDemandWorker`), `75e1f80` (on-demand photo cleanup and docs).
  - TDD: the new tests failed first (8 failures, 4 errors against stubs); afterwards `./mvnw test` 2520 tests, 0 failures, 0 errors, 0 skipped.
  - The variable-name test documents existing Spring behaviour, so it had no red step.
  - No code outside `photos` marks rows `LIMPIEZA_PENDIENTE`; closure only counts them.
- [x] F2 Local run from the app: upload from the repair, view, delete, and photos inside the ZIP.
  - Phone-sized browser against the local API, with files on disk standing in for Cloudinary, 2026-12-21. Cloudinary itself was not exercised.
  - Upload, gallery and full image worked; the ZIP held the photo with the same bytes that were uploaded.
  - With storage failing, the delete answered 503 and left `LIMPIEZA_PENDIENTE`; once storage was back, the planned pass removed the object 59 s later.
  - Found and fixed in the frontend (`bb3d29f`): a session renewal closed the open gallery and cut an upload in progress.
- [ ] F3 Owner: R2 variables (see `photos-r2.md`) and `photos.private.enabled=true` in Railway, then a real check.

## Constraints
- TDD (runner: `./mvnw test`, PostgreSQL ITs with Testcontainers). No migrations. Conventional commits without attribution.
- Every existing guarantee stays: durable target before any provider call, leases, bounded pages, receipts.

## Acceptance criteria
- With no photos, or only associated photos inside retention, the worker makes no periodic query.
- An abandoned upload is removed after its 15 minutes while the service is up, or after the next start.
- A failed provider deletion is retried with growing delays and never forgotten.

## Next step
F3, after the owner approves publishing both repositories.
