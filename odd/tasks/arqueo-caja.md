# Cash closing (Cierre de caja), stage 3 of sales + expenses + cash closing

Status: published 2026-12-25 with the owner's yes (backend `a2257ea`, web `ccc5ac4`; Railway healthy, Cloudflare build
success). Authorized by the owner ("Dale, arrancá con el Cierre de caja").

## Problem and outcome

The owner asked to close the cash with a person in charge: how much came in, how much went out, and whether what is in the
drawer matches. Charges (`cobros`), counter sales and expenses (`salidas`) already add up on their own. Outcome: count the
cash, write it down, and see "Faltan $ 2.000", "Sobran" or "Coincide", with who closed and when.

It is useful for a workshop with someone at the counter. Whoever works alone can ignore it: it never blocks anything.

## Decisions

- Nothing happens until the owner starts it, writing how much cash there is now. That is the switch: no setting.
- No daily opening. A closing covers from the previous one until now, whether that is one day or four, and says so. The next
  one starts with what was left in the drawer.
- Expected = what was left + cash charges - cash expenses, by when they were registered. Only cash; other methods are
  checked against the bank and are already in Cobros.
- An expense written down after a closing with a date before that closing's day is not subtracted: that cash was already
  missing when it was counted. The screen says how much that is.
- Voiding a cash charge (or expense) from before the last closing counts as cash that goes out (or comes back) when it is
  voided. It has its own line.
- "What stays in the drawer" is what was counted unless they say less. The rest is shown as taken out; it is not a `salida`,
  so it does not change Cobros or the expenses.
- Any user closes, and whoever closes sees the whole account and the difference (owner's decision, 2026-12-25; it was hidden
  from employees before). Without it they cannot tell a wrong count nor explain what is missing. They see totals, not who
  withdrew or was paid. An employee's history has only their own closings, of any day.
- Cash that was missing and comes back is registered by counting again: that closing has it left over and the note says why.
  The app adds the differences since the last start, says what is still missing, and while counting says when it is made up
  for. It is a sum of what is stored, so voiding a closing corrects it by itself.
- The numbers of a closing are stored and never recalculated. A mistyped one is voided, with who and why: only the latest,
  by the owner always and by its author for 10 minutes. The next closing then starts from the one before.
- Starting again (after months without closing) is only for the owner and stays in the history.
- If a movement comes in while someone is counting, saving is refused with the new total instead of storing a difference
  that was not on the screen.
- PRO only for writing. Same `operacion_id` protection as the rest.
- Code name `arqueo`: in this repository "closure" and "cierre" already mean closing the workshop's account.
- The menu has no room for a tenth item. It lives next to Salidas as a second tab, with a link from Cobros.

## No movement may be lost or counted twice

Each closing takes the workshop row for update and then reads the clock, so a movement belongs to exactly one closing by
its timestamp. A charge that is being saved at that moment could take its time before the closing and commit after it, and
then be in neither. Charges and voids take a shared lock on the workshop row, after their own row lock, before reading the
clock; two of them never wait for each other. Sales and expenses already take it for update when they are registered.

## What must know the new table

Same list as `salidas.md`: closure guard, erasure category `ARQUEOS` (10 batches), profile suppression, inventory, ZIP sheet. The operative Excel does not get it: it is a report of
customers, orders and movements, and the ZIP already has every closing.

## Tasks

- [x] A1 Backend: V69, start, close, current state, history, void; shared lock; H2 and PostgreSQL tests with simultaneous
  movements
- [x] A2 Backend: closure guard, erasure, inventory; ZIP
- [x] A3 Web: "Cierre de caja" tab (start, close, result, history, void), link from Cobros, "¿Qué incluye?", public texts
- [x] A4 Full checks in both repos, phone and desktop walkthrough with messy data, docs
- [x] A5 Whoever closes sees the result; differences made up for in a later closing

TDD on. Runners: `./mvnw test`, `./mvnw clean verify`, `-Pit-heavy`, `npx vitest run`, `scripts/e2e-docker.sh`.
Native review is off clone-local in both repos. Delivery: one batch, single branch per repo, published after the owner's
yes (backend first).

## Evidence

- Backend `1fc0c36`: `clean verify` 2,802 unit and 969 integration tests (10 skipped: `EmailDeliveryGuardPostgresIT`, opt-in);
  heavy 39. Without the shared lock, `aMovementThatWaitsForAClosingIsLaterThanTheClosing` fails.
- Web `47d984b`: 3,069 unit tests, 46 release checks, build. Browser: 322 of 323 in the full run; the one that failed was
  the new desktop test, whose simulated server did not answer the expenses summary. Fixed and repeated with the mobile one: 5 of 5.
- By hand on the local stack, phone and 1024 px: start with cents, a sale while counting (new total, what was typed stays),
  leaving a part, a backdated expense, voiding an old sale (negative total, explained), and a count by an employee.
- A5, backend `fe77cce`, web `ccc5ac4`: `clean verify` 2,803 unit and 970 integration tests (the same 10 skipped); heavy 39.
  Web 3,072 unit tests, 46 release checks, build, and the full browser run. By hand as an employee on a phone: 5,000 missing
  yesterday, brought back today, closed again with a note, and nothing pending; the owner sees both closings.
- Not checked: a real iPhone; the ZIP sheet in Excel or Google Sheets.

Next step: the owner tries a real closing on the phone, also with an employee user.
