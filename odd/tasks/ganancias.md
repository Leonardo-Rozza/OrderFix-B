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

- [ ] G1 Backend: V58, snapshot, endpoint, `ganancia` in the detail, account data export column. Route:
  delegated writer (2+ non-trivial files).
- [ ] G2 Frontend: cost field in the part form, Ganancia card, cost dialog. Route: delegated writer.
- [ ] G3 Full checks in both repos, hands-on on the local stack, screenshots for the owner.
- [ ] G4 Deploy, backend first. Needs the owner's go-ahead.

## Notes

- Delivery strategy: ask-on-risk; one branch per repo, pushed as one batch.
- Open question for the owner: employees can already read and edit the article's cost in Inventario. Not
  changed here.
- The Engram mirror is pending (MCP unavailable).
