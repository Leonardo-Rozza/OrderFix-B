# Leave whenever they want: baja and arrepentimiento buttons

Status: in progress on `feat/baja-y-arrepentimiento` in both repositories. Nothing published.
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
- [ ] B4 Screenshots and the owner's opinion, then the long suites
- [ ] B5 Publish, server first: the web needs the endpoint. Needs the owner's yes

TDD on. Runners: `./mvnw test`, `./mvnw verify` (JDK 21, Docker) and `npm test`, Playwright in the web.

## Evidence
- B1 `c68ff43`: `ConsumerRequestIT` 16/16 on PostgreSQL with the real admission guard, `PostgresMigrationIT` 11/11 at V73, filters 27/27.
- B2 (web): the new tests failed first for the missing screens, then 1409 of the focused web tests passed. `SuscripcionResultadoPage` failed
  once under load and passed alone (11/11). Browser: the whole path from the landing passes at 320, 390, landscape and WebKit.
- Pending: a run of web and server together, `./mvnw verify`, `npm test`, lint and the full `scripts/e2e-docker.sh`.
