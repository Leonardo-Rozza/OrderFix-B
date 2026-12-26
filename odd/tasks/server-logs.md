# Server logs with a support code (stage L1 of A5)

Status: published on 2026-12-25, backend `4684d87` and then web `6612f48`. Production answers `X-Support-Code`. Authorized by the owner on 2026-12-25 ("Dale, arrancá con la etapa 1"), on a branch, without publishing.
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
- [x] S1 Redaction, safe cause and JSON format, with tests that real driver messages lose their data. `8290a5f`, RED observed, 48
  targeted tests green.
- [x] S2 Support code per request in the header and in every line; one line per request with route, status, duration, workshop, user.
  `2b428dc`. Tests and code were written together: no separate RED. Also removed the free-text motive of a stock adjustment from the
  log: it could hold a customer's name and production writes it today.
- [x] S3 Silent failures with their cause: export, closure, deletion, emails, jobs. `b52db7f`. A sweep of every `catch` that neither
  logged nor rethrew added photos, R2, the identity checks and the planning of jobs (`HiddenFailure`). Eight tests that forbade any
  cause now require it and still forbid the private text. For the sites of the sweep only the helper has its own test.
- [x] S4 Mercado Pago: the cause of each failed attempt, and an error when an event uses up its attempts (also when it was
  interrupted in its last one). `af8dc84`, RED observed as a compilation error, 299 targeted tests green. Never tried against MP.
- [x] S5 Web: show the code on server errors (toasts, panels, export and closure pages); the crash screen stops claiming that it was
  recorded. Web `0bf05f4`, RED observed, 815 tests of the touched areas green.
- [x] S6 Guide in Spanish: how to look for a code and what each line means. Full suites and a real run with the packaged jar.
  Guide in `docs/operations/registros.md`. Backend at `af8dc84`: 2913 unit, 992 integration (10 skipped, as before) and 39 heavy tests,
  0 failures. Web: 3125 Vitest tests, tsc, ESLint, build and 47 release checks. Real run on PostgreSQL: every line was JSON, also
  when the start failed; a broken table gave a 500 whose code, read on the screen, led to the cause and its line; a rejected row kept
  only "[detalle oculto]"; no name, phone, email, password, tracking code or token of the test appeared in the output.
  `scripts/e2e-docker.sh`: green. Pending: reading the lines in Railway after publishing.

## Checks
TDD on (project habit): RED observed, then GREEN. Backend `./mvnw clean verify` and `-Pit-heavy`; web Vitest, tsc, ESLint, build,
release checks and `scripts/e2e-docker.sh`. Gentle AI review stays off (clone-local, owner's decision).

## Delivery
One branch per repository (`feat/registros-servidor`, `feat/codigo-de-ayuda`), one commit per task. Publishing needs its own yes,
backend first.
