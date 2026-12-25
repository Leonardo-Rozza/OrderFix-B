# Expenses (Salidas), stage 2 of sales + expenses + cash closing

Status: finished, not published, 2026-12-24. Branch `feat/salidas` in both repos (the web one starts from `67906f3`, a test-only
fix that was waiting for the next batch). Authorized by the owner ("Dale, arrancá con Salidas"); publishing needs its own yes.

## Problem and outcome

OrdenFix records what comes in (`cobros`, from repairs and sales) and nothing of what goes out, so nobody can know the
difference for a day or a month, and a later cash closing could never balance. Outcome: register an expense, a purchase
of goods or a withdrawal in a few seconds, see who did it, and see in Cobros what came in, what went out and the difference.

Order agreed: 1. Ventas (published), 2. Salidas (this), 3. Cierre de caja (optional, needs its own yes).

## Decisions

- One row per expense: amount, method (same list as `cobros`), category, detail, day, who registered it. Never deleted
  nor edited: a mistake is voided with who and why.
- Categories, a closed list: goods and parts, shipping, rent + services + taxes, salaries, owner's withdrawal, other.
  "Other" must say what it was.
- The day can be in the past (up to 12 months) for the owner, because rent is often written down a day later; never in
  the future. An employee only registers today's.
- Any user registers. An employee sees only their own of today and voids their own for 10 minutes, like Ventas.
  Salaries and withdrawals are registered only by the owner (400 `SALIDA_SOLO_TITULAR`).
- Cobros shows "Entró / Salió / Diferencia" only to the owner. The V55 switch lets an employee see today's charges, and
  it was turned on before expenses existed: it must not start showing salaries or withdrawals.
- It says "Diferencia", not "Queda": it is what was registered, not the balance of a drawer or an account.
- Ganancias does not change (owner's rule: no fixed expenses there). A purchase is already counted there as the cost of
  each part when it is used or sold; subtracting the purchase too would count it twice.
- A purchase does not add stock; the form says that stock is added in Inventario.
- PRO only for writing, like Ventas; without PRO it can be read.
- Retries: `operacion_id` unique per workshop. Same data returns the first one, different data is a 409.

## What must know the new table

- V33 closure guard: its table list is closed, so the table gets a small guard of its own with the same rule.
- V37 erasure: no parent row leaves with the expenses, so they need their own category, `SALIDAS`: the two CHECKs, the
  delete guard and the batch function are replaced with the category added, and nothing else changed.
- V38 profile suppression must refuse while there are expenses left.
- Java side: erasure `Category`, progress, candidates, worker limit, closure inventory.
- ZIP (sheet "Salidas") and the operative Excel (sheet "Salidas").
- Not changed: recovery checkpoint surfaces. Like Ventas and stock history, a restored backup is already told apart by
  the erasure receipts surface.

## Tasks

- [x] S1 Backend: V68, register, list, summary, void, plan feature; H2 and PostgreSQL tests
- [x] S2 Backend: closure guard, erasure category, inventory; ZIP and Excel; owner's block in `/api/caja`
- [x] S3 Web: Salidas screen (register, list, summary, void), menu, "¿Qué incluye?"
- [x] S4 Web: Cobros with Entró / Salió / Diferencia; texts of Números, Funciones and plans
- [x] S5 Full checks in both repos, phone and desktop walkthrough with wrong and messy data, docs

TDD on. Runners: `./mvnw test`, `./mvnw clean verify`, `-Pit-heavy`, `npx vitest run`, `scripts/e2e-docker.sh`.
Native review is off clone-local in both repos. Delivery: one batch, single branch per repo, published after the
owner's yes (backend first).

## Evidence

Commits: backend `e6e4a81`; web `fa68d65` (S3), `66d40f8` (S4), `23fd552` (browser test of the new Cobros text).

- RED observed for S1 (12/12 failed with 404). The S2 tests and the web tests were written next to the code, no separate RED.
- Backend `clean verify`: 2,786 unit and 945 integration, 0 failures, 10 skipped (`EmailDeliveryGuardPostgresIT`, needs a
  special property). `-Pit-heavy`: 39.
- Web: 3,044 unit, types, eslint, build, 46 release checks.
- Browser tests: 318 passed, no retries. A first run had 7 failures: 4 expected the old Cobros text (fixed) and 3 timed
  out; those 3 passed unchanged in the second run. The machine was overloaded in the first one; the cause is not proven.
- Walkthrough in the local app with V68 on a real PostgreSQL, 1280, 1100, 1024 and 375 px, as the owner: zero, negative,
  huge and three-decimal amounts, 31 February, future and old dates, unknown category, HTML and emoji in the detail, 200
  and 201 characters, the same operation sent twice at once (one row), void, and the difference in Cobros.
- Found there: with nine items the menu overlapped the wordmark by 41 px at 1100 px. Fixed, with a browser test.
- Not checked: the employee's screen by hand (only automated tests), a real iPhone, the new sheet in Microsoft Excel.

## Next step

Publish, backend first and then the web, only after the owner's explicit yes. Then stage 3 (cash closing), its own yes.
