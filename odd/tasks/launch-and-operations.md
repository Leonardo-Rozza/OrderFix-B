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

To check before the first run: how the sandbox reaches a target with a private address (its egress blocks them by default), the
terms of the hosting provider for this kind of test, and the real cost with a small budget.

## A4: launch checklist
- Owner: compare the two public example keys with Railway; monotributo and invoicing data; lawyer review; Mercado Pago production
  credentials and fee; Resend Pro; a full workshop day in practice.
- Terms, privacy and refund texts published, with the release guard back to its public mode (narrow the PRO amount rule first).
- Railway always on, `MAX_LIVE_JOBS=4`, contact email variables, Search Console.
- Database backup, and a restore actually tried (`docs/runbooks/cierre-recuperacion-backup.md`).
- The minimum of A5 before the first real charge: browser and server errors with an alert, an external check that the service
  answers, and an alert for payments that could not be processed.
- Then, in one publication: charges, `CONTRATACION_ABIERTA` and `SUBSCRIPTION_EMAILS_ENABLED`.

## A5: observability (to be evaluated with the owner)
Today: Sentry is integrated in the web with sensitive data filtered, but only works with `VITE_SENTRY_DSN`. The server writes to the
Railway log; it has no error collector, no identifier per request and no alerts.
Goal: from an error, know the screen, the request, the workshop by its internal id, the published version and the cause.
- Request identifier shared by web and server, shown to the user as a code they can send to support.
- Server errors grouped and alerted, next to the web ones.
- Searchable logs with a retention limit. Never names, phones, PINs, tokens or tracking codes.
- Few alerts, each with what to do.
Compare tools and prices when this block starts.

## A6: maintenance and handbook
- One handbook page per module: what it does, rules, screens, tables, what can fail and where to look.
- One index of all the owner's applications: hosting, services, costs, expiry dates, backups.
- Calendar with reminders. A critical vulnerability does not wait for its date.
  - Monthly: grouped dependency updates (Dependabot already opens them), errors of the month, costs.
  - Quarterly: restore a backup, accounts and permissions, scanners.
  - Every six months: major versions, full security run, key rotation review, handbook and legal texts.
  - Yearly: domain, prices, providers.
- Reminders arrive by a channel the owner chooses; not created yet.
