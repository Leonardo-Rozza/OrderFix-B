# Server logs with a support code (stage L1 of A5)

Status: in progress. Authorized by the owner on 2026-12-25 ("Dale, arrancá con la etapa 1"), on a branch, without publishing.
Parent plan: `odd/tasks/launch-and-operations.md`, block A5.

## Objective
When something fails, know where, to which workshop, in which version and why, starting from a short code the user can send.

## Why
Today the log is plain text without request, workshop or version; about fifteen failures are recorded without their cause or not at
all; a Mercado Pago event that uses up its attempts stays failed in silence; and the web says "Ya quedó registrado" when it is not true.

## Scope
- Backend: `observability` package, request filter, one JSON line per event, silent failures with their cause.
- Web: the support code on server errors, and an honest crash screen.
- Out: Sentry (L2), alerts (L3), owner's status page (L4), Americanos (L5).

## Constraints
- No name, phone, email, PIN, pattern, password, token or tracking code in the log. Exception messages can carry row values, so they
  are left out: the class, the SQL state and the place in our code are enough to find the failure.
- The code is made by the server. One sent by the client is never trusted nor stored.
- The route is the pattern (`/api/seguimiento/{codigo}`), never the address, which can carry a tracking code.
- No migration, no new dependency, no new service, nothing for the owner to configure.

## Tasks
- [ ] S1 Redaction, safe cause and JSON format, with tests that real driver messages lose their data.
- [ ] S2 Support code per request in the header and in every line; one line per request with route, status, duration, workshop, user.
- [ ] S3 Silent failures with their cause: export, closure, deletion, emails, jobs.
- [ ] S4 Mercado Pago: the cause of each failed attempt, and an error when an event uses up its attempts.
- [ ] S5 Web: show the code on server errors; the crash screen stops claiming that it was recorded.
- [ ] S6 Guide in Spanish: how to look for a code and what each line means. Full suites and a real run with the packaged jar.

## Checks
TDD on (project habit): RED observed, then GREEN. Backend `./mvnw clean verify` and `-Pit-heavy`; web Vitest, tsc, ESLint, build,
release checks and `scripts/e2e-docker.sh`. Gentle AI review stays off (clone-local, owner's decision).

## Delivery
One branch per repository (`feat/registros-servidor`, `feat/codigo-de-ayuda`), one commit per task. Publishing needs its own yes,
backend first.
