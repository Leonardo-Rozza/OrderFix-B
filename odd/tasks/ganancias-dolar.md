# New module: Ganancias, stage 3 (cost in dollars and suggested price)

## Objective

Parts are bought in dollars and repairs are sold in pesos. Let an ADMIN store an article's cost in dollars, keep
its cost in pesos current, and see what price to charge so the workshop does not fall behind. Owner go-ahead
2026-12-19 ("Bueno genial, sigamos con la etapa 3"). Stages 1 and 2: `ganancias.md`, `ganancias-mes.md`.

Branch `feat/ganancias-dolar` in both repos. The backend one also carries `17b625f` (stage 2 deploy record).
TDD: on (project practice). Runners: backend `./mvnw` with JDK 21 (CI: `clean verify -Pit-fast`), frontend
`npx vitest`, e2e `scripts/e2e-docker.sh`. Engram mirror: pending (MCP unavailable).

## Rules

- **Dollar rate.** Default: central bank series 4, "Tipo de cambio minorista (promedio vendedor)", the same
  service and daily job style as inflation. The last published day is used and its date is always shown. A
  workshop whose supplier charges another rate can set its own, which then wins until it is cleared.
- **Why configurable:** suppliers charge official, blue or their own rate; no single choice fits every workshop.
- **Article cost:** in pesos or in dollars, never both. A dollar cost is converted with the current rate on every
  read and rounded to cents (HALF_UP).
- **Used parts stay a snapshot in pesos.** Linking an article copies its cost in pesos at that day's rate. A later
  rate change never touches a part already used. A part's cost can be typed in dollars; the form converts it and
  sends pesos.
- **Suggested price** = cost in pesos x (1 + markup / 100), rounded up to the next $ 100. The markup is a workshop
  setting with no default: until the ADMIN sets it there is no suggestion, and the screen says how to get one.
  It is a markup on cost ("le sumo 40 % al costo"), not a margin on the sale price.
- **Never applied on its own.** The ADMIN taps "Usar".
- **Price behind** (`precioAtrasado`): the sale price is under 95 % of the suggested one. The 5 % tolerance keeps
  daily rate moves from marking everything.
- **ADMIN only:** cost, dollar cost, suggestion, "price behind" and the settings. An employee never receives them
  and what they send is ignored; their edits keep the stored values.
- No plan gate on the settings: a part typed by hand uses them too. Inventory writes stay PRO.

Suggested price examples, shared by both test suites: cost 33000, markup 40 -> 46200. Cost 32983.60, markup 40 ->
46200 (46177.04 rounded up). Cost 100, markup 0 -> 100. Cost 100.01, markup 0 -> 200. Cost 0 -> no suggestion.

## API contract

- `GET /api/precios/config` (ADMIN):
  `{ dolar: { valor, origen: "OFICIAL" | "PROPIO", fecha, desactualizado } | null,
     dolarOficial: { valor, fecha } | null, dolarPropio: number | null, recargo: number | null }`.
  `dolar` is the rate in use; `fecha` (YYYY-MM-DD) is the published day, or the day the own rate was set.
  `desactualizado`: official and published more than 7 days ago (Argentine calendar); always false for PROPIO.
- `PUT /api/precios/config` (ADMIN) `{ dolarPropio: number | null, recargo: number | null }`: replaces both and
  returns the same shape. `dolarPropio` 1 to 9999.99 with 2 decimals; `recargo` 0 to 1000 with 2 decimals. Sending
  the same own rate keeps its date.
- `ArticuloResponseDTO` adds `costoUsd | null`, `precioSugerido | null`, `precioAtrasado: boolean`. `costo` is
  always pesos (converted when the cost is in dollars). For an employee: null, null, false.
- `POST` / `PUT /api/inventario`: optional `costoUsd`, 0 to 9999.99 with 2 decimals. With `costoUsd` the cost is in
  dollars; a non-null `costo` next to a non-null `costoUsd` is a 400. On PUT, `costoUsd` absent on an article priced
  in dollars keeps the dollar cost (pages loaded before this release do not know the field); `costoUsd: null`
  switches to pesos with the `costo` sent.
- `GET /api/inventario/precios-atrasados` (ADMIN): list of active articles with `precioAtrasado`, like `/stock-bajo`.
- Limits keep every product inside `NUMERIC(10,2)`: 9999.99 x 9999.99 < 99999999.99.

## Tasks

- [x] D1 Backend: V60, dollar client and job, settings, article cost in dollars, suggestion, list, data export
  columns. Route: delegated writer (2+ non-trivial files). Commits `e50a5e2`, `6dede5b`, `f386c71`, `02f7765`,
  `38e778d`. The central bank HTTP client is now shared by inflation and the dollar.
  - Full `clean verify -Pit-fast` at `38e778d`: 2384 tests and 768 integration tests, 0 failures, 10 skipped.
  - A suggestion that does not fit the money column is dropped, not capped.
- [x] D2 Frontend: settings dialog, $ / US$ switch on cost fields, suggestion with "Usar", "Precios atrasados" view.
  Route: delegated writer, then inline fixes. Commits `b63c92b`, `971ee7c`, `5bd2791`, `6f2ae5f`, `12fcdbd`, `0ec4f6d`.
- [x] D3 Parent review, full checks in both repos, hands-on on the local stack, screenshots for the owner.
  - Frontend at `0ec4f6d`: 2342 unit tests, tsc and eslint clean, 202 Docker e2e passed with no retries.
  - Hands-on with synthetic data at 320, 390 and 1280 px, light and dark: settings, article, part and closed-repair
    cost in dollars, list of prices behind. A part already used kept its cost after the rate changed. The job ran
    against the real central bank and restored one deleted and one altered day.
  - Found and fixed on screen: missing space in the settings dialog, long texts, the mobile toolbar, and the "$" cut
    from its number at the end of a line.
  - Known limit: a cost typed in dollars on an old repair uses today's rate, not the one of that day. The date is shown.
- [x] D4 Deploy 2026-12-19, backend first (owner: "Si, dale subi la etapa 3"). Backend `f92097d` on Railway:
  deployment success, `/actuator/health` UP. Frontend `0ec4f6d` on Vercel: the live files contain the new screens.
  Not checked in production: the screens behind login.
  - Follow-up: the dollar's date should move past 2026-12-18 after the next published day (job at 20:15 Argentine
    time). If it does not, Railway cannot reach the central bank, and December's inflation will not arrive either.

## Out of scope

Bulk price update, suggested price for budget items and labour, rates other than the central bank's read
automatically, and the effect of the dollar on past months.
