# Mercado Pago: price per subscription, founder price and no dead ends

Status: M1 to M7 published 2026-12-25 with the owner's yes (backend `e5871e1`, V70; web `489f857`), charges off; M8 needs the owner. Authorized by the owner on 2026-12-25 ("Dale vamos a pulir el
módulo de MP. Vamos a dejarlo impecable"). Not authorized: publishing, turning charges on, touching the owner's Mercado Pago
account, real payments, annual plans (recommended for later; the owner has not answered).

## Problem and outcome

The module was built with one global price and never ran a real cycle. Reading all of it found cases where a paying workshop
loses what it paid for, or cannot leave. Outcome: each subscription keeps the price it was contracted at, the first 20
workshops get $ 14.900 for 6 months and then $ 24.900, and nobody ends up worse than on the free plan or unable to cancel.

## What was wrong

1. Every amount is compared with the global `MP_AMOUNT`: changing the price rejects the payments of whoever already pays.
2. Cancelling sends `canceled`; the documentation says `cancelled`. Our code refused that answer.
3. Mercado Pago answers 400 to a second cancellation. If the first answer is lost, the retry can never be confirmed.
4. A first payment rejected during the trial ends the trial and leaves `PRO/VENCIDA`, which cannot even register repairs.
5. Cancelling (or letting expire) a checkout that was never paid ends the trial too.
6. A paused or overdue subscription has no way out on the screen: it cannot be cancelled nor contracted again.
7. Closing the account records that the renewal must be cancelled, but nothing cancels it: Mercado Pago keeps charging.
8. An unpaid checkout is reused forever, with the price of the day it was opened.
9. Whoever had PRO, let it expire and opened a new checkout without paying was shown an overdue PRO. Found while rereading
   the finished code; opening a checkout now leaves the plan as it is.

## Decisions

- The price is stored on the provider link when the checkout is prepared and never changes (database guard). A retry with the
  same idempotency key sends the same amount. Cancelling never depends on the amount.
- A founder link stores both amounts and the number of months. Both are valid charges for that link: Mercado Pago keeps the
  old amount on charges it had already generated, and nobody loses PRO because the change was late.
- The change to the regular price is made by the reconciliation, once the founder months are paid. It counts payments, not
  dates: a month that was not paid does not use up the offer.
- Whoever cancels keeps the founder months left if they come back. Nobody is punished for a failing card.
- The quota counts workshops that paid with the founder price plus checkouts opened in the last 48 hours. Two workshops
  taking the last place at the same second may both get it: that costs one discount, a lock would cost a shared row.
- The offer shown is always the one that will be charged. If an unpaid checkout has other terms it is cancelled in Mercado
  Pago first and a new one is opened.
- `VENCIDA` closes PRO but keeps the free quota. Being behind on a payment is never worse than not having contracted.
- Refunds, chargebacks and a pause still remove PRO at once (existing contract, not changed here).
- Changing `MP_AMOUNT` only affects new subscriptions. Raising the price of existing ones needs its own feature.

## Tasks

- [x] M1 Price stored per subscription (V70), validation against it — `4f18124`
- [x] M2 Cancellation: spelling, lost answers, independent of the amount — `4f18124`
- [x] M3 No dead ends: trial kept, free quota kept, outdated checkout replaced — `4f18124`
- [x] M4 Founder price: offer, quota, change to the regular price, notice email — `4f18124`
- [x] M5 Closing the account cancels the renewal in Mercado Pago — `5c065d4`
- [x] M6 Web: offer, what is paid and when it changes, ways out when paused or rejected, result screen, texts — web `757108f`, `7953848`, `4c0cf8e`
- [x] M7 Runbook, API docs, full checks in both repos, walkthrough on phone and desktop
- [ ] M8 Cycle with test accounts: pay, renew, reject, change of price, cancel (owner's steps in Mercado Pago)

## Checks

TDD on (tests exist in both repos and the owner's rule is to try broken cases): RED observed before each change.
Backend `./mvnw clean verify` and `verify -Pit-heavy`; web Vitest, tsc, ESLint, build, release checks, `scripts/e2e-docker.sh`.
Native review is off clone-local in both repos.

Evidence, 2026-12-25:

- Backend `clean verify`: 2,840 unit and 992 integration tests, 0 failures, 10 skipped (opt-in email delivery guard, as before).
  `verify -Pit-heavy`: 39, 0 failures. The first full run failed on one old expectation (the offer has five fields now); one
  targeted run failed because Docker did not answer in time, and passed when repeated.
- Web: tsc, ESLint, build and the 46 release checks pass. Unit tests: 3,104, 0 failures. Browser suite:
  324 passed; two of `account-access-exit` timed out on a cold machine and passed on the retry and again when run alone
  (8 s instead of 31 s).
- V70 applied to a local copy at V69; the runbook queries run there. Walkthrough with made-up data on phone and desktop,
  light and dark: trial, subscriber with 2 of 6 charges, cancel dialog, paused, result screen while waiting. It found three
  texts that did not fit a subscriber (heading, free card, badge), fixed in web `4c0cf8e`.
- Not exercised: any call to Mercado Pago, sandbox or real. Every provider answer in the tests is simulated.

## Only a real cycle can confirm

Whether the payer must use the same email as the workshop's contact, whether the webhook topics arrive for subscriptions, how
many times a rejected charge is retried, and that the new amount reaches the next charge. The documentation does not say.

## M8: what the test cycle needs
2026-12-27, trial running with the test seller and buyer. Found so far, both fixed with a failing test first, not published:
- `e4201bf`: the subscription name reached the payment page as "SuscripciÃ³n" (Spring reads `.properties` as ISO-8859-1).
- `1afcb4d`: charges were searched with `limit=50` and Mercado Pago answers 400 from 20 up, so every reconciliation failed. Now 12.
  The order `sort=date_created&criteria=desc` is accepted, but whether it is honoured is still unchecked: it needs two charges.
Case 1 (open and leave): checkout created as pending, no charge, free trial untouched.
Case 2 (rejected, `FUND`): no PRO, trial untouched, charge stored as `cc_rejected_insufficient_amount`. Mercado Pago cancels the
subscription after that first rejection, so trying again creates a new one. The notices were rejected (key of the wrong mode) and the
reconciliation found it alone in about two minutes: half of case 4, still to be seen with an approved charge.
An unpaid checkout with other terms was cancelled in Mercado Pago and replaced by the app.
Case 3 (approved, `APRO`): $14.900 charged, PRO active until 2027-01-27, next charge the same day, the four notices valid and processed.
Case 6 (cancelled from the Plan screen): cancelled in Mercado Pago in the same request, PRO kept until 2027-01-27, notice processed.
Case 4 (approved, every notice answered 503): the reconciliation found the charge alone and gave PRO until 2027-01-27, second workshop.
Extra case: that one was cancelled from Mercado Pago, not from OrdenFix; the notice came in and PRO stays until the paid date.
Pending: 5 and 7, with a third workshop. The free plan said "1 Empleados" while the server allows only the owner: fixed in the web.

### M11: Mercado Pago limits the reconciliation
- [x] On 2026-12-27 at 19:00 UTC the scheduled reconciliation of the trial got three 429 answers in a second, with only three
  subscriptions: the first request was already refused and the cycle kept asking. Now a 429 ends the cycle, the ones left go first in the
  next one, and there is a second between subscriptions (`MP_RECONCILIATION_PAUSE`). The limit itself is not documented for us.

### M12: what the third workshop showed (2026-12-27)
- [x] Paid $14.900 and paused by the owner. The buyer has no pause option; the seller has it in "Planes de suscripción", Clientes.
  The notice arrived at once: PRO closed, free quota, `renovacion.estado = PAUSADA`.
- [x] A pause took PRO away with a month already paid, while a cancellation kept it until its date. The owner decided on 2026-12-27 that a
  pause keeps it too, without the 3-day margin, and that a refund ends it at once.
- [x] The plan screen told a paused workshop to reactivate in Mercado Pago, which depends on the seller. It now says until when PRO lasts
  and how to go on from OrdenFix: cancel and start the renewal again.
- [x] A refund ended PRO but left the renewal charging. A full refund of the last month now cancels it too (owner, 2026-12-27); a failed
  cancellation is retried with the notice. A partial refund or a chargeback ends PRO and leaves the renewal as it is.
- [x] Refunding a duplicated charge took PRO away, against the published terms. The other charge (within 15 days) now keeps it.
- [x] Real refund on 2026-12-27: the owner started the renewal of CeluShop again after restoring it (nothing charged, next charge
  2027-01-27) and refunded its $14.900 from the seller's account. Within 2 seconds of the first notice the workshop was on the free plan and
  the new renewal was cancelled, in OrdenFix and in Mercado Pago.
- [x] Case 7 seen with real notices on 2026-12-27: the owner closed CeluShop at 20:48 UTC, the renewal was cancelled in Mercado Pago two
  minutes later (read there too, `cancelled`) and its notice was processed. Restored by the owner: PRO until 27/01/2027, renewal cancelled,
  and the button to start it again. Closing by oneself stays off in production, where closures are handled by hand.
- [x] Closing cancels the renewal, and restoring within the 7 days left the workshop on the free plan with paid days left. The owner decided
  on 2026-12-27 that it keeps PRO until the paid date (and its courtesy), renewal cancelled and ready to start again. A refund received while
  closed is read when it is restored, because the database does not let the plan change while the account is closed.
- [x] Mercado Pago sent the payment notices before its invoice existed (404). The retry came a minute later in the trial and would take up
  to five in production, while the return screen gives up at 60 seconds. Now it is tried again after 5, 10 and 20 seconds, never after
  a 429; the default attempts went from 8 to 11 to keep the later ones.
- [x] With PRO paused or expired the PRO card listed what the workshop had lost as if PRO did not include it. It now lists what PRO
  includes, and a paused one reads "en pausa" instead of "vencido".

### M10: celebrate becoming PRO (asked on 2026-12-27, for later)
The return screen only said "Ya sos PRO" and the owner wanted something better: an animation and the new features to enjoy.
- [x] First payment: the crown lands, repair tags jump and the six PRO features light up one by one, each one opening its screen. Once per
  payment; with reduced motion only the final state is shown.
- [x] Renewal started again: its own calmer message with the next charge, since nothing new was unlocked. Opening the address by hand, or
  coming back in another browser, shows a plain confirmation.
- [x] What the owner went to do is kept in the browser when leaving for Mercado Pago (`retornoPago.ts`), because the server's answer does not
  tell a first payment from a renewal.
- [ ] The owner's opinion, with the captures and the trial copy, before the long suites.

### M9: start a cancelled renewal again
Asked by the owner on 2026-12-27 after cancelling from Mercado Pago and finding no way back. Server `feat/mercado-pago-ensayo`, web
`feat/reactivar-renovacion`, neither published.
- [x] Measured first. `start_date` 45 minutes ahead is ignored and Mercado Pago charges at once; 31 days ahead becomes 31 free days,
  authorizes without charging and keeps the first charge on that date (tried by the owner with a test card). It counts whole days.
- [x] Server: a new subscription starts on the last paid day; on that same day it is charged at once and the month is added. The paid days
  stay tied to the subscription that charged them until the new one charges, so dropping, pausing or cancelling the new one never takes
  them. A refund of the paid month still ends them. No migration was needed.
- [x] A reactivation checkout is replaced after an hour, because its days are counted when it is created.
- [x] The $0 card validation Mercado Pago sends with a later first charge is ignored instead of failing and being retried.
- [x] Web: button, price and date on the plan screen; the return screen waits for the renewal, not just for PRO.
- Checks: 318 focused server tests, 24 on PostgreSQL, web unit tests of the changed screens, 7 browser tests of the plan screen. The new
  server tests were written before the code but not observed failing (they need its new signature); the web ones were.
- [x] Tried by the owner with a test card on 2026-12-27 (Taller Ensayo): nothing charged, new subscription authorized, first charge
  2027-01-27, paid days untouched, 5 founder charges left, card validation notice ignored.
- [x] Complete suites in both repositories before publishing. 2026-12-27: 2,980 unit and 1,000 integration tests of the server without
  failures (10 more skipped as always: they need a separate database), 3,184 of the web, types, linter, build, 47 of the public
  release check and 330 in the browser. The owner approved the welcome screen (M10) the same day.
- Unknown: the date when a checkout is confirmed long after it was opened, and the real charge on the day the paid term ends.
- Six subscriptions were created by a script with the test seller's token to measure this. One is authorized (the buyer cancels it).
The production application also has one key per mode: load the one of production mode in Railway.

2026-12-27: the local stack is ready (`ops/mercado-pago-ensayo`, checked with `--sin-mp`: V72 on an empty database, web and API under one
address, notices logged and switchable, everything stops together). Missing: the two test accounts and their application (owner),
`claves.env`, and installing `cloudflared` (owner's yes).


The owner's part, in their Mercado Pago developer panel (credentials are typed by the owner, never pasted in a chat):

1. Create an application for subscriptions, separate from the one that will charge.
2. Create two test accounts for Argentina: one seller and one buyer.
3. Signed in as the test seller, create an application there and use its production credentials: Mercado Pago issues no test
   credentials for subscriptions (`/subscriptions/integration-test`, read 2026-12-26). Load them in a separate test instance with
   its own empty database, never in production. A test account from 2026-09-12 may already exist; look first.

Charges are monthly in the code, so the renewal and the change of price cannot be seen in one session. The step by step for the
owner is `docs/operations/activar-sentry-y-probar-mercado-pago.md`.

Then, together: contract, reject a first payment, renew, reach the change of price (a short `MP_FOUNDER_MONTHS`), pause,
cancel, and close an account. The full matrix is in `docs/runbooks/mercadopago-release.md`.
