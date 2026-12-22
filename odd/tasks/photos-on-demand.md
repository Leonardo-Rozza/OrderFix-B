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
- [ ] F1 On-demand cleanup and shared scheduler (delegated: 2+ non-trivial files).
- [ ] F2 Local run from the app: upload from the repair, view, delete, and photos inside the ZIP.
- [ ] F3 Owner: Cloudinary variables and `photos.private.enabled=true` in Railway, then a real check.

## Constraints
- TDD (runner: `./mvnw test`, PostgreSQL ITs with Testcontainers). No migrations. Conventional commits without attribution.
- Every existing guarantee stays: durable target before any provider call, leases, bounded pages, receipts.

## Acceptance criteria
- With no photos, or only associated photos inside retention, the worker makes no periodic query.
- An abandoned upload is removed after its 15 minutes while the service is up, or after the next start.
- A failed provider deletion is retried with growing delays and never forgotten.

## Next step
F1.
