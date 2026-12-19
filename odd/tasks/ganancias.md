# New module: Ganancias, stage 1 (profit per repair)

## Objective

Show an ADMIN how much each repair leaves after the cost of its parts. Owner go-ahead 2026-12-19 ("Si dale
arranca con la etapa 1 de Ganancias"). Later stages, not authorized yet: 2, monthly summary against
inflation; 3, cost in dollars and suggested price.

**Why now:** a used part stores its sale price but not its cost. The article's cost is overwritten on every
edit, so past margins are lost every day this is missing.

Branches: `feat/ganancias` in both repos. The backend one also carries `fix/reparacion-wording` (6eb68e1).
TDD: on (project practice). Runners: backend `./mvnw` with JDK 21 (CI: `clean verify -Pit-fast`), frontend
`npx vitest`, e2e `scripts/e2e-docker.sh`.

## Rules

- **Snapshot.** `repuestos.costo` (nullable unit cost) is copied from the article when the part is linked to
  it. Later changes to the article's cost do not touch it. Changing the quantity keeps it; relinking to
  another article takes that article's cost.
- **ADMIN only.** An employee never receives a part's cost or the profit, and a cost sent by one is ignored;
  their edits keep the stored value. Parts an employee loads from inventory still take the article's cost.
- **Missing is not zero.** With any counted part without a cost, the profit is `null` and the screen asks for
  the cost. 0 is a valid cost.
- **Profit = total to charge - cost of parts.** The total is the existing `calcularTotal()`. It can be negative
  (warranty work, for example).
- **Returned parts do not cost.** A part whose stock went back on cancellation is left out. The other parts of a
  cancelled repair count.
- **Cost can be loaded on a closed repair.** It changes neither the total, the collections nor the stock.
  It has its own ADMIN endpoint because closed repairs refuse part edits.
- **No backfill.** Existing parts stay without a cost: the article's current cost may not be what was paid. It
  is offered as a suggestion that the ADMIN confirms.
- Fixed expenses (rent, wages) are out of scope, and the screen says so.

## API contract

- `POST` / `PUT /api/repuestos`: optional `costo` (>= 0, 8 integer digits and 2 decimals), honoured for ADMIN only.
  Absent means "take it from the article" on create or relink, and "keep it" otherwise. On PUT, an explicit
  `null` from an ADMIN clears it.
- `PATCH /api/repuestos/{id}/costo` with `{ "costo": 1234.50 }` (required): ADMIN only, any repair state, 200
  with the part.
- `RepuestoResponseDTO.costo`: `null` for an employee.
- `GET /api/reparaciones/{id}` adds `ganancia`, `null` for an employee:
  `{ total, costoRepuestos, ganancia | null, repuestosSinCosto: [{ id, nombre, cantidad, costoSugerido | null }] }`.
  `costoRepuestos` adds the known costs; `costoSugerido` is the linked article's current cost.

## Tasks

- [x] G1 Backend: V58, snapshot, endpoint, `ganancia` in the detail, account data export column. Route:
  delegated writer (2+ non-trivial files). Commit `3f89b00`.
  - RED: 14 of 15 flow tests failing, and `GananciaOrdenTest` did not compile. GREEN: 21/21.
  - Full `clean verify -Pit-fast`: 2307 tests and 766 integration tests, 0 failures, 10 skipped.
- [x] G2 Frontend: cost field in the part form, Ganancia card, cost dialog. Route: delegated writer, then
  inline fixes from the parent's review. Commits `4482d3c`, `5d3dffb`, `8ff9d55`, `9b4c7cb` and the decimal fix.
  - `MoneyInput` has an opt-in `cents` mode, used by the two cost fields only. Every other money field still
    takes whole pesos.
  - Parent review: a typed or pasted decimal point was read as thousands (1234.50 became 123450), and a wrong
    cost on a closed repair could not be corrected. Added "Cambiar" next to the cost in Repuestos.
  - Hands-on: "850.50" inserted in one event was still stored as 85050. Fixed, with a test.
  - `e2e/navigation-mobile.spec.ts:84` gets `test.slow` on webkit: three different steps hit the 30 s limit.
- [x] G3 Full checks in both repos, hands-on on the local stack, screenshots for the owner.
  - Final code, backend `33b391c`: `clean verify -Pit-fast`, 2310 tests and 766 integration tests, 0 failures,
    10 integration tests skipped.
  - Final code, frontend `6be95c3`: 2178 unit tests, tsc and eslint clean, 182 Docker e2e passed.
  - Hands-on ran before the Inventario cost was hidden; that last change is covered by tests only.
- [x] G4 Deploy 2026-12-19, backend first (owner: "Si dale, ocultalo y subilo"). Backend `33b391c` on Railway:
  deployment success, `/actuator/health` UP. Frontend `6be95c3` on Vercel: the live files contain the new texts.
  Not checked in production: the screens behind login.

## Notes

- Delivery strategy: ask-on-risk; one branch per repo, pushed as one batch.
- Owner decision 2026-12-19 ("Si dale, ocultalo y subilo"): the article's cost is hidden from employees in
  Inventario too. They never receive it, a cost they send is ignored and their edits keep the stored one.
- Local preview on macOS: the app's preview process cannot read the external disk. Run the jar and a copy of the
  frontend from the internal disk.
- The Engram mirror is pending (MCP unavailable).
