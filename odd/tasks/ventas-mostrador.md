# Counter sales (Ventas), stage 1 of sales + expenses + cash closing

Status: Published 2026-12-24 with the owner's yes (backend `ce8d95f`, web `890b434`, CI green in both; the backend image build was run again because Maven Central answered 429).
Branches: `feat/ventas-mostrador` in both repos.

## Problem and outcome

A workshop with a counter also sells cases, chargers and loose parts. OrdenFix only records money tied to a repair,
so those sales are missing from Cobros and from stock. Outcome: sell from the inventory or a loose item, charge it,
and see it in Cobros and Inventario with who did it.

Order agreed: 1. Ventas (this), 2. Salidas (expenses), 3. Cierre de caja (optional). The closing goes last because
without sales and expenses it never balances. Earlier idea: `odd/tasks/arqueo-caja.md` on local branch
`docs/cash-closing`.

## What was taken from Americano's (`src/modules/{cash,sales,products}`)

Taken: a single money ledger; nothing is deleted, a mistake is voided with who and why; everything or nothing in one
transaction; each line copies name, price and cost of the moment; a retry never charges twice; payment method is not
preselected; change is a help and is not stored; undo right after selling puts the items back in the ticket; the
barcode reader is a keyboard that ends in Enter; count first and see the expected amount later (stage 3); charging is
never blocked by the drawer (stage 3).

Left out: purchases, categories and favourites, blind stock count, debts, two payment methods in one sale.
Different here: stock never goes below zero (database check since V53, repairs already work this way), so selling more
than there is is refused and the screen offers to correct the stock.

## Decisions

- One ledger: a sale is charged as a row of `cobros` with `venta_id` instead of `reparacion_id` (exactly one of the
  two). Cobros, Inicio and the future closing add up without a second sum. The table allows several per sale later.
- `cobros` stores who registered it from now on, also for repairs. Older rows stay without it.
- Loose item: name and price, no article, no stock. The price of any line can be changed before charging.
- PRO only, like Cobros; lines from the inventory also need Inventario.
- Any user sells. An employee sees only their own sales of today and never costs or totals of the workshop. The owner
  sees and voids any sale; the seller can undo their own for 10 minutes.
- Voiding returns the stock unless the person says the products did not come back.
- Ganancias shows sales apart from repairs; the inflation comparison does not change.
- Workshop erasure: sales go with their last `cobro` (trigger), so the V37 categories stay as they are.

## Tasks

- [x] V1 Backend: V66, sell, list, detail, void, stock history
- [x] V2 Backend: Cobros with sales, Ganancias, Excel, ZIP, closure inventory
- [x] V3 Web: sell screen, charge, undo
- [x] V4 Web: sales list, void, Cobros, Ganancias, stock history, "¿Qué incluye?"
- [x] V5 Full checks in both repos, phone and desktop walkthrough, docs

TDD on. Runners: `./mvnw test`, `./mvnw clean verify -Pit-heavy`, `npx vitest run`, `scripts/e2e-docker.sh`.
Native review is off clone-local in both repos. Delivery: local branch, one batch, published after the owner's yes.

## Evidence

- V1 `19883d3`: `VentasTests` 14 on H2; RED was not observed (the package did not exist).
- V2: RED observed first (2 Ganancias, 1 Excel, 1 ZIP). Full `./mvnw test`: 2654 tests, 1 failure, the fixed list of
  plan features in `SuscripcionServiceTest`, which now includes `ventas`; that class passes (20) after the change.
  On PostgreSQL: `VentasMigrationIT` 4, `VentaConcurrencyIT` 4, `PostgresMigrationIT` 10,
  `WorkshopOperationalDeletionIT` 51, `WorkshopExportSnapshotServiceIT` 24, `WorkshopClosureDeletionInventoryIT` 16,
  `ProtectedExcelExportIT` 9. `-Pit-heavy` is pending for V5.
- V3 and V4, web branch from `454ba88`: `bfff118` (sell, list, void, menu), `b538d00` (Cobros and Ganancias), `df512cd`
  and the commit after it (public pages, browser tests). RED observed for the sell screen (module missing) and the list
  (8 failing); the Cobros row and the Ganancias block were tested after writing them.
- Web checks: Vitest 2940, browser suite 295 (Chromium, 320, 390, landscape, WebKit), release script 46, tsc, eslint, build.
- Walkthrough on the local stack with PostgreSQL: V66 applied over existing data; sold with change, sold a loose item on
  a 390 px screen, voided without returning stock, undid a sale, sold more than the stock. Stock, `cobros`, item costs and
  the profit of the period matched by hand (21,210 - 14,557.72 = 6,652.28).
- Fixed during the walkthrough: total and Cobrar stay visible on short screens; payment methods in three columns.
- Not checked: a real barcode reader and a real iPhone.
- `-Pit-heavy`: 39 passed.
- Full `clean verify` after the last change: 2654 unit and 912 integration tests, 0 failures, 10 skipped.

## Next step

Owner reviews it and decides on publishing: backend first, then the web. Stages 2 and 3 need their own yes.
