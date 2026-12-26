# Sentry in the server and the web (stage L2 of A5)

Status: in progress. Authorized by the owner on 2026-12-26 ("Sí dale, dejalo listo y a la noche lo conectamos"): on a branch, without
publishing. Parent plan: `odd/tasks/launch-and-operations.md`, block A5. Follows `odd/tasks/server-logs.md` (L1).

## Objective
Know that something is failing, where and in which version, without waiting for a customer to tell, and reach the server log from the
support code.

## Why
The logs answer "what happened with this code", but somebody has to look. The web already had Sentry code, never switched on, and it
would send the user's email, the text of the searches and the labels of the buttons, which can hold a customer's name.

## Decisions
- Server: only the core library `io.sentry:sentry`, fed from the log lines that already pass through our filters. The Spring starter
  was discarded: it reads the request (address, headers, person) and sends the original exception message, which can repeat a row.
- What is reported: `error` lines. From libraries, only those with an exception, because Hibernate also writes at `error` a duplicate
  that the application answers well. `warn` stays in the log.
- Limits on both sides (the free plan includes 5,000 errors a month): a fallen database must not use up the month in minutes.
- Web: the workshop number instead of the email. No performance measurement, no clicks, no console, no searches.
- Without `SENTRY_DSN` / `VITE_SENTRY_DSN` nothing is started and nothing is sent.
- Source maps are uploaded only when the build has the token, and are never published. A failed upload does not stop the publication.

## Out of scope
Alerts and the external check (L3), owner's page (L4), Americanos (L5), the Sentry account, its keys and publishing.

## Tasks
- [ ] T1 Server: failures reach Sentry without private data, with version, support code, workshop and limits.
- [ ] T2 Server: a test failure on demand to check the connection, and the variables.
- [ ] T3 Web: internal number, nothing private, support code, version, limits.
- [ ] T4 Web: source maps.
- [ ] T5 Guides and privacy drafts in both repositories.
- [ ] T6 Full suites, and a real run of both sides against a fake Sentry in this machine.

## Checks
TDD on (project habit): RED observed, then GREEN. Backend `./mvnw clean verify` and `-Pit-heavy`; web Vitest, tsc, ESLint, build,
release checks and `scripts/e2e-docker.sh`. Gentle AI review stays off (clone-local, owner's decision).

## Delivery
One branch per repository: `feat/sentry-servidor` (on top of `docs/guias-sentry-mp-artex`) and web `feat/sentry-web`. Publishing needs
its own yes, backend first.
