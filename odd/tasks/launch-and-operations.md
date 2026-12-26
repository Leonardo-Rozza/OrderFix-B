# From here to launch, and running it afterwards

Status: plan only, requested by the owner on 2026-12-25. Each block needs its own go-ahead before it starts.

## Objective
Look for vulnerabilities with an autonomous tool, activate charges safely, and afterwards know where and why something fails.
The observability and maintenance blocks must be reusable in the owner's other projects.

## Order
- [ ] A1 First security run with ARTEX, charges off.
- [ ] A2 Mercado Pago test cycle (M8 in `mercado-pago-pulido.md`).
- [ ] A3 Second security run, with Mercado Pago in test mode: subscriptions, webhooks, plan changes, closing.
- [ ] A4 Launch checklist (below).
- [ ] A5 Observability.
- [ ] A6 Maintenance calendar and module handbook.

## A1 and A3: ARTEX (github.com/BaaRai/ARTEX, AGPL-3.0, Go)
Read on 2026-12-25 without installing it: README, SECURITY, INSTALL, compose files, SANDBOX and advisories.
- What it adds: agents that chain steps and keep the request and response behind each finding. Our earlier round (`hard-tests.md`)
  used scanners and own tests; ZAP covered one role and Mercado Pago was off.
- Young project (repository created 2026-10-08, latest release v0.7.2 of 2026-12-14). Fixed in the last two releases: critical remote
  execution through text in the tested site (0.7.1) and shell commands outside the task sandbox (0.7.2). Use the latest release, never `main`.
- Its runner mounts the Docker socket, which gives control over every container of that machine.
- Each worker takes up to 2 GB by default. The owner's Mac has 8 GB, 4 GB of them for Docker, and 8.4 GB free on the system disk.
- It needs a model: a paid API key, or a local model that this Mac cannot hold.

Rules for the runs:
1. Never on the owner's Mac, and never against production, Railway, Cloudflare, Mercado Pago, Resend or any third party.
2. A temporary Linux machine used for nothing else, with a copy of OrdenFix, its own empty database, invented workshops and keys made
   for the run. Erase it at the end. No production value may be on it.
3. Emails off and photos in a separate test bucket or off. In A3, only Mercado Pago test credentials, loaded by the owner. The scope
   excludes Mercado Pago itself; its API is only reached by our server.
4. Release pinned, console reachable only through a tunnel, target gate on, Turbo off, budget per task (tokens, turns and money) set
   before starting. The owner loads the API key; it is never pasted in chat.
5. Two workshops, one titular and one employee in each, plus an anonymous visitor.
6. A finding counts only when it is reproduced by hand. Each confirmed one gets a test that fails first, then the fix.

Prepared on 2026-12-25, nothing contracted or run: `ops/security-lab/` and the guide `docs/operations/prueba-seguridad.md`.
- Private address: allowed when the operator adds it to the task scope, never loopback nor Docker's own networks. The copy gets its
  own address (`10.77.0.1`), closed for everything except the application.
- Hosting: Amazon EC2 allows it on own machines; DigitalOcean needs written consent; Hetzner does not say.
- Model: DeepSeek V4 Pro, chosen by the owner on 2026-12-26 because of its cost; Claude Sonnet 5.6 if it is not enough. A short
  trial decides.
- Published to `main` on 2026-12-26 (`e10f27e`), CI green. New order asked by the owner: Sentry (L2), Mercado Pago (A2), then ARTEX.
  Step by step: `docs/operations/activar-sentry-y-probar-mercado-pago.md`.
- Tried on the Mac without ARTEX: the copy, its two workshops and the check. `network.sh` and `setup.sh` never ran on Linux, and the
  image was assembled from a packaged jar instead of the full Docker build. The real cost stays unknown until the short trial.

## A4: launch checklist
- Owner: compare the two public example keys with Railway; monotributo and invoicing data; lawyer review; Mercado Pago production
  credentials and fee; Resend Pro; a full workshop day in practice.
- Terms, privacy and refund texts published, with the release guard back to its public mode (narrow the PRO amount rule first).
- Railway always on, `MAX_LIVE_JOBS=4`, contact email variables, Search Console.
- Database backup, and a restore actually tried (`docs/runbooks/cierre-recuperacion-backup.md`).
- The minimum of A5 before the first real charge: browser and server errors with an alert, an external check that the service
  answers, and an alert for payments that could not be processed.
- Then, in one publication: charges, `CONTRATACION_ABIERTA` and `SUBSCRIPTION_EMAILS_ENABLED`.

## A5: observability (evaluated 2026-12-25, waiting for the owner's yes)
Goal: from an error, know the screen, the request, the workshop by its internal id, the published version and the cause.

What the code does today:
- The web has Sentry with sensitive data filtered, but the published bundle carries no DSN: nothing is reported, although the
  crash screen says "Ya quedó registrado". Once on, it would send the user's email; it has to send the internal id.
- The server logs plain text with no request identifier, workshop or version, and has no error collector or alerts.
- `ExportHttpExceptionHandler` and `WorkshopClosureHttpExceptionHandler` turn an unexpected exception into "unavailable" without
  logging it. The closure, renewal and deletion jobs log that they failed, but not the cause.
- A Mercado Pago event that uses up its 8 attempts stays failed and nobody is told.

Compared (official pages, 2026-12-25):
| Option | Free plan | Fit |
|---|---|---|
| Sentry | 5,000 errors and 5 GB of logs a month, 30 days, 1 user, 1 uptime and 1 cron monitor; Team 29 USD a month | Chosen: already in the web, supports Spring Boot 4 and Next.js |
| Grafana Cloud | 50 GB of logs a month, 14 days | Strong for logs and charts; more to learn, errors are not its focus |
| Better Stack | 10 monitors, 100,000 exceptions, offered for personal projects | Second choice for uptime |
| Axiom | 25 USD a month platform fee on its Cloud plan | More volume than we need |
| GlitchTip | 1,000 events a month hosted | Simpler Sentry; self-hosting is one more service to keep alive |
| Railway alone | Hobby 7 days, Pro 30 days; reads JSON logs | Kept as the full log, not enough alone |
An own log viewer is discarded: it would fail together with the application it has to explain.

Stages:
- [x] L1 Server, no account needed: request identifier returned to the web and shown as a support code, one JSON line per event with
  workshop id, user id, route, duration and version, the silent failures above with their cause, and a filter with tests that no
  name, phone, email, PIN, token or tracking code gets out.
  Published on 2026-12-25 (backend `4684d87`, web `6612f48`): `odd/tasks/server-logs.md`, guide in `docs/operations/registros.md`.
- [ ] L2 Sentry in server and web, joined by the request identifier, with the version and source maps. The owner creates the account
  and loads the DSN. Name the provider in the privacy text.
  Code finished on 2026-12-26 on local branches, not published: `odd/tasks/sentry.md`.
- [ ] L3 Few alerts, each with what to do: new error, payment not processed, email rejected, job that did not run. The external
  check starts when Railway stays on, because it would wake the service.
- [ ] L4 Owner's status page (payments, emails, jobs, closures). Needs a role above the workshop, which does not exist today.
- [ ] L5 Reusable guide and the same setup in Americanos (Next.js).

## A6: maintenance and handbook
- One handbook page per module: what it does, rules, screens, tables, what can fail and where to look.
- One index of all the owner's applications: hosting, services, costs, expiry dates, backups.
- Calendar with reminders. A critical vulnerability does not wait for its date.
  - Monthly: grouped dependency updates (Dependabot already opens them), errors of the month, costs.
  - Quarterly: restore a backup, accounts and permissions, scanners.
  - Every six months: major versions, full security run, key rotation review, handbook and legal texts.
  - Yearly: domain, prices, providers.
- Reminders arrive by a channel the owner chooses; not created yet.
