# Ganancias, stage 2 (monthly summary against inflation)

## Objective

Show an ADMIN how much the workshop worked and earned each month, and whether that beat inflation. Owner
go-ahead 2026-12-19 ("Dale sigamos!", after stage 2 was offered as the next step). Stage 1 is in
`odd/tasks/ganancias.md`. Stage 3 (cost in dollars, suggested price) is not authorized yet.

**Why:** with monthly inflation, a higher number than last month can still be less money.

Branches: `feat/ganancias-mes` in both repos. TDD: on (project practice). Runners: backend `./mvnw` with JDK 21
(CI: `clean verify -Pit-fast`), frontend `npx vitest`, e2e `scripts/e2e-docker.sh`.

## Rules

- **Month of a repair = month of its `fechaEntrega`**, state ENTREGADO only, Argentine calendar. Same rule as the
  dashboard's monthly figures, so both screens agree.
- **Worked total** (`total`) adds `calcularTotal()` of every delivered repair. It is not what was collected: that
  is Cobros, and the screen says so.
- **Profit** adds `GananciaOrden` of the repairs with every cost loaded. Repairs with a missing cost are left out
  of the profit and listed. Missing is not zero. With no complete repair the profit is `null`.
- **Comparison is against the previous month, in this month's money:** `previous * (1 + inflation of the month / 100)`.
  The real change is a percentage with one decimal, and `null` when the adjusted previous figure is not positive.
- **The month in progress is not compared** with a full one.
- **Profit is compared only when both months have every cost.** The worked total never needs costs.
- ADMIN only: 403 for an employee. No plan gate: reading Cobros is not gated either.
- Fixed expenses are out of scope, and the screen says so.

## Inflation

- Source: central bank of Argentina, no key: `GET https://api.bcra.gob.ar/estadisticas/v4.0/Monetarias/27?limit=24`,
  monthly variation in percent, dated on the last day of each month. JDK 21 connects with its default trust store.
- `V59__inflacion_mensual.sql`: `mes DATE` primary key (first day), `valor NUMERIC(6,2)`, `actualizado_at`.
  Seeded with the 30 official months 2024-06 to 2026-11, so the screen works even if the source is unreachable.
- One daily job upserts what the source returns (values can be revised). A failure logs a warning without the body
  and keeps the stored values. No request ever waits for the central bank.
- The month's figure is published around the middle of the next month; until then the reason is
  `INFLACION_PENDIENTE`.

## API contract

`GET /api/ganancias?mes=YYYY-MM` (default: current month). 400 for a malformed or future month or one before 2020-01.

```json
{
  "mes": "2026-11",
  "enCurso": false,
  "reparaciones": 12,
  "total": 900000.00,
  "costoRepuestos": 310000.00,
  "ganancia": 590000.00,
  "sinCosto": [{ "id": 7, "codigo": "ORD-2026-0007", "equipo": "Samsung A32", "repuestosSinCosto": 2 }],
  "anterior": { "mes": "2026-10", "reparaciones": 10, "total": 800000.00, "ganancia": 500000.00, "sinCosto": 0 },
  "comparacion": {
    "inflacion": 1.5,
    "total": { "anteriorAjustado": 812000.00, "variacionReal": 10.8 },
    "ganancia": { "anteriorAjustado": 507500.00, "variacionReal": 16.3 }
  },
  "sinComparacion": null
}
```

- `costoRepuestos` and `ganancia` cover the complete repairs only. `sinCosto` is an array at the top level, a count in
  `anterior`.
- `comparacion` is `null` when `sinComparacion` has a reason, in this order: `MES_EN_CURSO`, `SIN_MES_ANTERIOR`
  (no delivered repair in the previous month), `INFLACION_PENDIENTE`.
- `comparacion.ganancia` is `null` when either month has a missing cost or no profit figure.

## Tasks

- [x] M1 Backend: V59, inflation client and job, monthly calculation, endpoint. Route: delegated writer, then
  inline fixes. Commits `c5c312b`, `b41d140`.
  - Parent review: the daily job was transactional, so it held a database connection during the HTTP call. Fixed
    test first, together with rounding to the stored scale (a third decimal rewrote the row every day).
  - Full `clean verify -Pit-fast` at `b41d140`: 2342 tests and 766 integration tests, 0 failures, 10 skipped.
- [x] M2 Frontend: `/ganancias` page, navigation entry, month switcher, comparison. Route: delegated writer, then
  inline fixes. Commits `2ba0011`, `cf9368d`, `46958ae`.
  - Parent review: "Le ganaste a la inflación: 10,8 % más que octubre" replaces "Trabajaste un 10,8 % más que la
    inflación", "precios" replaces "plata" (owner preference), and partial figures say how many repairs they cover.
- [x] M3 Parent review, full checks in both repos, hands-on on the local stack, screenshots for the owner.
  - The first full e2e run exposed a real bug as a flaky test: a quick second tap on the month arrows was lost,
    because the target month came from the painted one. Reproduced in a unit test, then fixed.
  - Frontend at `aec1798`: full Docker e2e 189 passed and 1 flaky (the board walk on webkit, 21 to 36 s against a
    30 s limit in older runs too; it now has `test.slow`). The month test passed 32 of 32 without retries.
  - Unit suite at `aec1798`, repeated with less load: 2232 passed. An earlier run had one `DateInput` timeout with
    too many workers; alone it passes.
  - Hands-on with synthetic data: October, November and December, a missing cost loaded from the list, light and
    dark, 390 px, 1024 px and 1280 px. The job ran against the real central bank and restored one deleted and one
    altered month.
  - Not checked: whether Railway's servers can reach the central bank. The seed covers up to 2026-11.
- [x] M4 Deploy 2026-12-19, backend first (owner: "Si, subirlo"). Backend `ee7f08e` on Railway: deployment
  success, `/actuator/health` UP. Frontend `84bedb8` on Vercel: the live files contain the new screen.
  Not checked in production: the screen behind login.
  - Follow-up around 2027-01-15: December's inflation should appear on its own. If it does not, Railway cannot
    reach the central bank.

## Notes

- M1 and M2 run at the same time: different repositories, joined only by the contract above.
- Delivery strategy: ask-on-risk; one branch per repo, pushed as one batch.
- The Engram mirror is pending (MCP unavailable).
