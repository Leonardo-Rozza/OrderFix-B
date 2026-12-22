# Subscription emails and a 3-day renewal margin

## Objective
Tell the workshop owner by email what happens with their PRO plan, and stop a paying customer from losing PRO because a renewal charge arrives a few hours late.

## Problem and why
- No email exists about the plan, the trial, a payment or a cancellation.
- Paid access ends exactly one month after the last approved payment (`extendPaidTerm`), so a renewal charged later that day leaves a paying workshop on the free plan for a while.
- A rejected charge stores PRO/VENCIDA at once, even while the paid month is still running and Mercado Pago will retry.

Approved by the owner on 2026-12-22: the eight emails below and a 3-day margin.

## Scope
Margin, eight emails, durable delivery, a notice in the plan screen. Everything ships off.
Out of scope: legal invoices (they need the owner's monotributo and tax data the app does not store), enabling Mercado Pago, courtesy emails, marketing emails.

## Margin rules
- `MARGIN = 3 days`, one constant.
- Access lasts until `proPaidThrough + 3 days` while the renewal is not cancelled. A cancelled renewal ends exactly at `proPaidThrough`: that is the date the customer was promised.
- A `rejected` payment for a subscription with a paid term keeps PRO/ACTIVA; the date ends it. Without any paid term it grants nothing, as today.
- `refunded`, `partially_refunded`, `cancelled` and `charged_back` payments, and a paused preapproval, still remove access at once.
- `accesoProHasta` keeps meaning the paid date. New response fields: `cobroRechazado` (boolean: the latest charge was rejected and the renewal is not cancelled) and `margenHasta` (Instant: the end of the margin while PRO comes from payment, the renewal is not cancelled, and either the charge was rejected or the paid date passed; otherwise null).

## Emails
To the active owner (ADMIN) of the workshop. Dates are Argentine calendar dates as dd/mm/aaaa, amounts like `$ 24.900`. Each links to the plan screen.

| Type | When | Unique key |
|---|---|---|
| `PRO_ACTIVADO` | first approved payment of the workshop | payment |
| `PAGO_RECIBIDO` | later approved payment with nothing wrong before it | payment |
| `PRO_RECUPERADO` | approved payment after a rejected charge, or after PRO had ended | payment |
| `COBRO_RECHAZADO` | a current charge becomes rejected | invoice (one per invoice, never per retry) |
| `RENOVACION_CANCELADA` | cancellation first confirmed while the paid month is running | provider link |
| `PRO_POR_TERMINAR` | renewal cancelled, 3 days or less left, and cancelled more than 3 days before the end | paid-through instant |
| `PRO_TERMINADO` | paid access (margin included) ended within the last 7 days | paid-through instant |
| `PRUEBA_POR_TERMINAR` | trial with 3 days or less left, verified owner email only | trial end date |

Rules:
- Reconciliation re-applies every past invoice. An event is captured only on a real transition, only if it happened in the last 7 days, and the unique key makes it single.
- Capture joins the transaction that changes the subscription. Amount and date are stored in the event; recipient and body are not.
- Before sending, check that it is still true: drop (`DESCARTADO`) an "about to end" or "ended" notice if the workshop has PRO again (paid or courtesy) or, for "about to end", if the date passed.
- A closed or closing workshop gets none.

## Copy
Subject / body / button.
1. `PRO_ACTIVADO`: "Ya tenés PRO en OrdenFix" / "Recibimos tu pago de {monto}. {taller} tiene PRO hasta el {fecha}. Se renueva solo todos los meses; podés cancelarlo cuando quieras desde Planes." / "Ver mi plan"
2. `PAGO_RECIBIDO`: "Recibimos tu pago de PRO" / "Se renovó el PRO de {taller} por {monto}. Lo tenés hasta el {fecha}." / "Ver mi plan"
3. `PRO_RECUPERADO`: "Tu PRO está al día" / "Recibimos tu pago de {monto}. {taller} tiene PRO hasta el {fecha}. No tenés que hacer nada más." / "Ver mi plan"
4. `COBRO_RECHAZADO` with a paid term: "No pudimos cobrar tu PRO" / "Mercado Pago rechazó el cobro de {monto}. Seguís con PRO hasta el {fecha con margen}. Revisá que tu medio de pago tenga saldo o cambialo desde Mercado Pago: el cobro se vuelve a intentar solo." / "Ver mi plan". Without a paid term: "Mercado Pago rechazó el pago de {monto}, así que PRO todavía no está activo en {taller}. Revisá tu medio de pago en Mercado Pago."
5. `RENOVACION_CANCELADA`: "Se canceló la renovación de tu PRO" / "No se te vuelve a cobrar. {taller} sigue con PRO hasta el {fecha} y después pasa al plan gratis. Tus datos quedan guardados." / "Ver mi plan"
6. `PRO_POR_TERMINAR`: "Tu PRO termina el {fecha}" / "Cancelaste la renovación, así que ese día {taller} pasa al plan gratis: {resumen plan gratis}. Si querés seguir con PRO, suscribite de nuevo cuando termine." / "Ver planes"
7. `PRO_TERMINADO`: "Tu PRO terminó" / "{taller} pasó al plan gratis: {resumen plan gratis}. Tus datos siguen guardados y podés volver a PRO cuando quieras." / "Volver a PRO"
8. `PRUEBA_POR_TERMINAR`: "Tu prueba de PRO termina el {fecha}" / "Después {taller} pasa al plan gratis: {resumen plan gratis}. Tus datos quedan guardados." / "Ver planes"

{resumen plan gratis}: "{límite} reparaciones por mes, inventario y cobros en solo lectura, y solo entra el titular". The limit comes from configuration.

Payment emails end with: "Este aviso no es una factura." The word "plata" never appears.

## Delivery
- New table `suscripcion_email_eventos` (V64), following the states, lease and backoff of `reparacion_email_eventos`; ambiguous sends are never repeated.
- No periodic polling: the hosting sleeps when idle and any database traffic keeps it awake. Use the shared `OnDemandWorker`: after commit of a capture, at `available_at` for a retry, and once after startup.
- The dated notices are found by a scan at startup and once a day at 10:00 Argentine time.
- One flag, `ordenfix.suscripciones.email.enabled` (default false), plus `mail.enabled` and the recovery quarantine. With the flag off nothing is captured, scanned or sent.

## Tasks
- [x] S1 Margin in the policy, state service and response fields. `c481636`. Red first: 40 tests, 4 failures; green afterwards.
- [x] S2 The eight templates over one layout. `0c96f27`. `SubscriptionEmailTemplateTest` 12/12; template and tests were written together, no red observed.
- [x] S3 V64, capture on real transitions, delivery worker. `dc58dae`. PostgreSQL ITs: delivery 8/8, flag off 1/1; decisions 5/5. Written together with the code, no behavioural red observed.
- [x] S4 Dated notices scan. `6fe7fb2`. Red first against an empty scan (8 tests, 5 failures); green 8/8.
- [x] S5 Web: rejected charge and margin in the plan screen (web repository, `feat/subscription-emails`). `7919ddc`. Red first (5 tests).
- [x] S6 Local run with simulated payments and a rendered image of every email for the owner. Local fakes of Mercado Pago and the mail provider, signed webhooks, a copy of the review database. First payment, renewal, rejection, retry and cancellation came from webhooks and the app; the two ending notices from dates moved in the database. Eight emails, one each, also across a restart.
- [x] S7 Defect found on the way, older than this work: a retried charge that arrives as a new payment was refused by the service and by the V43 trigger. `228c477` accepts it only while the stored payment is rejected and was never approved (V65). Red first in a unit test and a PostgreSQL IT.
- [x] S8 The amount no longer splits across lines in the HTML. `aa8b68d`. Red first.

Route: delegated (2+ non-trivial files per task), one writer per repository. Delivery: local branch, published with the owner's yes.

## Constraints
- TDD on (runner `./mvnw test`, PostgreSQL ITs with Testcontainers). Conventional commits without attribution. RDD off in this clone by the owner's choice.
- Never send a real email. Never log recipient, amount or provider ids.

## Acceptance criteria
- A renewal approved up to 3 days late never shows the free plan; a cancelled renewal ends on its date.
- Re-running reconciliation over old invoices creates no email.
- Each event produces at most one email, also with two instances or a restart.
- With the flag off, behaviour is the same as before apart from the margin.
- With nothing pending the worker makes no query between daily scans.

## Observed
- Email table queries in the local run: one pass at startup, then none for the minute watched.
- Not verified: delivery through the real Resend account, the 10:00 run, and whether Mercado Pago really changes the payment id on a retry.
- For the launch checklist: with `MP_ENABLED=true`, `MercadoPagoEventRetryScheduler` queries the database every 5 minutes, so the hosting no longer sleeps.

## Next step
Publish with the owner's yes: backend first, then the web. `SUBSCRIPTION_EMAILS_ENABLED` stays off until payments are activated.
