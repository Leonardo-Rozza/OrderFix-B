# Leave whenever they want: baja and arrepentimiento buttons

Status: live since 2026-12-28. Both emails seen in production by the owner, with the same code.
Asked by the owner on 2026-12-28, taking Americanos (`src/modules/consumer-requests`, `/baja`, `/arrepentimiento`) as the model.

## Objective
Anybody can ask to stop paying PRO, to close the account or to withdraw from a contract, from the first screen and without signing in,
and gets a code on the spot.

## Current state
- The owner of a workshop already cancels PRO alone from Planes (`POST /api/pagos/suscripcion/cancelar`), confirmed by Mercado Pago.
- Closing the workshop exists in the server, but its screen is off in production: today it is asked for by email.
- There is no public button, no code and no record of a request. The terms say that withdrawing is asked for by email.

## What Disposición 954/2025 asks for (read 2026-12-28)
- Links named "BOTÓN DE ARREPENTIMIENTO" (art. 1) and "BOTÓN DE BAJA DE SERVICIO" (art. 4), at plain sight and on the first access.
- No registration nor any other step before the request; a code within 24 hours by the same means (art. 5).
- Withdrawing has exceptions (art. 3), among them a service already used or bought for a business. The baja button has none.
- Whether it applies to workshops is still question 2 for the lawyer. The buttons are shown anyway; the text promises nothing on refunds.

## Decisions
- One public form with the least data: what they ask for, the email and an optional comment. The code is shown on screen; the email only
  repeats it.
- The answer is the same whether or not there is an account with that email.
- Nothing is executed from the public form: anybody can write somebody else's email. A person checks who asks and does it. Whoever is
  signed in is sent to Planes, where cancelling is immediate.
- Not on the sign-in screen (owner, 2026-12-28): whoever goes in is not there to leave. The landing is the first access and has both.
- Emails are repeated until the provider accepts them: a duplicate is better than a lost request.
- No desk to answer from: OrdenFix has no role above the workshop (L4 of `launch-and-operations.md`). The operator gets an email with
  the state of the account, and answers and closes the request following `docs/runbooks/solicitudes-datos-y-cierre.md`.

## Tasks
- [x] B1 Server: table (V73), public endpoint, code, limits and both emails
- [x] B2 Web: buttons on the public site and Planes, link in Cuenta; `/baja` and `/arrepentimiento`
- [x] B3 Terms and privacy drafts (they go out in 1.1), questions for the lawyer and runbook
- [x] B4 Screenshots and the owner's opinion, then the long suites
- [x] B5 Published 2026-12-28 with the owner's yes, server (`d5011c8`) first and then web (`7196cf2`)
- [ ] B7 Answers reach the other side: `Reply-To` in both emails (asked by the owner 2026-12-28, `fix/respuestas-solicitudes`)
- [x] B6 One real request in production: the code by email and the alert in the mailbox (owner, 2026-12-28)

TDD on. Runners: `./mvnw test`, `./mvnw verify` (JDK 21, Docker) and `npm test`, Playwright in the web.

## Evidence
- B1 `c68ff43`: `ConsumerRequestIT` 16/16 on PostgreSQL with the real admission guard, `PostgresMigrationIT` 11/11 at V73, filters 27/27.
- B2 (web): the new tests failed first for the missing screens, then 1409 of the focused web tests passed. `SuscripcionResultadoPage` failed
  once under load and passed alone (11/11). Browser: the whole path from the landing passes at 320, 390, landscape and WebKit.
- Sign-in without the buttons (web `7196cf2`): its test failed first, then 37/37 with the public site and the requests.
- Web and server together (2026-12-28, local, PostgreSQL, mail off): request from the landing at 393x670, 201, code on screen equal to the
  stored one, both emails queued, sixth request from the same address answered 429.
- Server, full `./mvnw verify`: 2981 unit and 1016 integration tests, no failures, 10 skipped.
- Web: build and prerender; ESLint clean without the ignored `release-validation.local/`; 3200/3201 unit tests in two full
  runs, one of them on an idle machine: `SuscripcionResultadoPage` fails in the full run and passes alone. It fails the same way on `main`:
  Node blocks the test for 1.5 to 3.3 s while it loads a package from the external disk, so the 4 s poll lands past the 6 s wait. With a
  longer wait the full run of `main` passes 3184/3184. Not a fault of the screen; the wait is left as it is, outside this feature; release checks 47/47 with `TMPDIR` outside
  `/var`, whose symlink on macOS breaks one of them; Playwright in Docker 331 passed and 3 more on the retry, all in screens this branch does
  not touch.
- Not tried: real delivery of both emails, which are off locally.
- Production: the server answers 400 to an empty request and accepts the site's origin; the landing links both pages; CI green in both.
- Reply addresses (`33407b9`): the new tests failed first; then the full `./mvnw verify`, 2988 unit and 1017 integration tests, no failures, 10
  skipped. Not published. Pressing reply on a real email is still to be tried.
