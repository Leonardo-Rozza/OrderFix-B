# Resend HTTPS email delivery

Replace the three production SMTP paths with Resend's HTTPS API so OrdenFix can submit email from Railway Hobby. Keep existing business authorization, templates, admission limits and conservative delivery outcomes.

## Approved design and scope

- User approved the shared HTTPS design and feature-branch-chain organization on 2026-10-24. Java/runtime/framework upgrades are explicitly deferred until this feature finishes.
- Migrate account verification/password reset, repair-ready notifications, and closure/restoration notices. No silent SMTP fallback, automatic provider retry, schema change, or new deduplication contract.
- Use Java 21 HttpClient and existing JSON libraries, not a new SDK. The production endpoint is fixed to `https://api.resend.com/emails`; redirects are disabled and connection/request timeouts are finite.
- Prepare and validate payload before final permit consumption. Preserve fresh business authorization, transaction boundaries, tenant/lease checks, quarantine, opt-ins, daily quota, recipient cooldown and pre-reserved account admission.
- Keep acceptance distinct from inbox delivery. Treat ambiguous network/acceptance outcomes conservatively. Do not log secrets, recipients, tokens, payloads or provider response bodies.
- Keep `MAIL_ENABLED` and feature flags off by default. Use `API_KEY_RESEND` and `MAIL_FROM` for HTTPS. Retain the mail dependency initially because existing address validation uses InternetAddress.
- Authorized operations: local source/test/docs changes, feature branches, local work-unit commits, offline tests and loopback provider simulation. No push, PR creation, merge, deployment, real emails, production access, credential inspection or dependency downloads.

## Workflow and delivery

- Base: `d0888aa7244ad468f1364edf332606e85280bfa6`; feature branch: `codex/resend-https-email`. Initial working tree was clean.
- Organic delegated direct route. Prior read-only mapping covered 4+ files; each implementation unit touches multiple non-trivial source/test files and uses one bounded writer. Parent owns tracking, integration, commits and native transitions.
- TDD **ON**, retained explicit prior user approval documented in `odd/tasks/employee-email-status.md:15` and `odd/tasks/worker-failure-signals.md`. Observe RED before implementation, GREEN, then refactor.
- Runner: `JAVA_HOME=/Users/leonardorozza/Library/Java/JavaVirtualMachines/corretto-21.0.10/Contents/Home ./mvnw -o -B`. Focused Surefire tests per unit; broad `test` at closure; Failsafe physical PostgreSQL/loopback HTTP checks when available. Never substitute a compile failure for behavioral RED.
- RDD **ON**, decided by global setting, verified with read-only mode status. Candidate consent is separate and is not granted by implementation approval. Initial reviewed boundary is the base above.
- Delivery strategy: `ask-on-risk`; selected chain strategy: `feature-branch-chain`. Keep partial migration off main. Forecast: approximately 1,300–2,100 authored additions plus deletions across behavior, tests and docs. This is a planning estimate, not a reason to omit tests, compress code, or split incoherently.
- Planned dependency order: H1 → H2 → H3 → H4 → H5. Each verified work-unit commit is a future review slice. Actual PR boundaries and any indivisible over-budget slice exception remain pending; no remote PRs are authorized.
- Running committed authored count: 0. Native risk/consent outcomes and commit identities are recorded below, never inferred from checkboxes.

## Tasks and acceptance

- [ ] **H1 — Shared HTTPS client and local contract tests.** Route: delegated writer (new client plus non-trivial test). Fixed endpoint, Bearer auth, JSON text/HTML/UTF-8, bounded timeouts, no redirect/retry, validated preparation and redacted data representations. Fake or loopback HTTP only. Expected slice: 350–500 lines. Rollback: remove unused shared client and its tests/docs; current runtime remains SMTP until adapters migrate.
- [ ] **H2 — Account sender over HTTPS.** Route: delegated writer (adapter and admission/privacy regressions). Preserve public contracts, one reservation, final consume, template alternatives, disabled behavior and generic public responses. Include focused documentation. Expected slice: 250–400 lines. Rollback: restore account SMTP adapter with its tests; no persisted state changes.
- [ ] **H3 — Repair-ready delivery over HTTPS.** Route: delegated writer (adapter/configuration and permission/uncertainty tests). Preserve both fresh permission checks, guard order, no I/O in transactions, opt-ins and worker ACK/state semantics. Expected slice: 300–450 lines. Rollback: restore repair adapter and tests without changing captured events.
- [ ] **H4 — Closure/restoration delivery over HTTPS.** Route: delegated writer (independent adapter and physical transport/lease tests). Preserve owner/event/lease refresh after admission, permit consumption and conservative post-send handling. Replace local SMTP transport coverage with local HTTP coverage rather than deleting it. Expected slice: 300–500 lines. Rollback: restore closure adapter and corresponding tests; no schema changes.
- [ ] **H5 — Configuration, operations and final verification.** Route: delegated writer (configuration contract, docs and tests). Remove active SMTP settings and runtime sender usage, document Railway variables and redacted troubleshooting; keep default-off gates. Broad tests and applicable physical integration/packaging checks; report unavailable checks. Expected slice: 100–250 lines. Rollback: revert configuration/docs together with adapter work before enabling production.

## Verification evidence

- H1 behavioral RED: 49 assertion failures, zero errors/skips with a minimal compilable client stub (`/private/tmp/resend-https-proof/h1-red-local.log`). The preceding sandbox attempt had 49 loopback binding errors and is infrastructure failure, not RED.
- H1 final focused GREEN: `-Dtest=ResendEmailClientTest test`, 51 passed, zero failures/errors/skips, 23.380 seconds (`/private/tmp/resend-https-proof/h1-final.log`). Parent read the client, tests, operational note and observed proof. `git diff --check` passed.
- H1 local HTTP harness covers actual POST/JSON/UTF-8/auth, no I/O during preparation, rejected/ambiguous responses, strict loopback seam, foreign requests, redaction, interruption, no redirects/retries, 16 KiB streaming response bound, and deadlines over stalled headers and body.
- H1 implementation footprint: 563 authored additions across shared client, contract tests and the existing operational guide, before tracking. This is one cohesive transport/contract unit after the planned slicing pass, above the planning estimate; no code or tests were compressed or dropped. Any future indivisible PR slice over the review-size policy needs explicit exception or a meaningful split. No PR is currently authorized.
- Parent broad offline Surefire suite: `test`, 8,748 passed, zero failures/errors/skips, BUILD SUCCESS in 1:46 (`/private/tmp/resend-https-proof/h1-broad.log`); the 51 client cases are included in this total, not additional. The same suite used local-only test-socket escalation.
- PostgreSQL/Failsafe, packaging and deployment checks have not run. H1 changes no database or runtime wiring, so its runtime harness is the observed loopback HTTP contract suite, not a PostgreSQL/provider claim. The local Docker socket was inaccessible within the sandbox; this is not evidence of a database or application failure.
- Real-provider delivery, deployed Railway variables, DNS/domain verification and inbox delivery remain unverified and outside this local change.

## Progress and next step

Tracker and full Engram mirror were read back and reconciled before H1 delegation. H1 client is implemented and focused/broad tests pass, but it is not wired to runtime adapters and its task remains open until the work-unit commit is observed. Next: commit H1, record its identity, assess that committed slice against the current reviewed boundary, and follow the returned native consent/transition without assuming approval. H2–H5 remain unimplemented; runtime email still uses SMTP.
