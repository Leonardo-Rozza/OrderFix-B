# Module review: Inventario

## Objective

Leave inventory (articulos, stock adjustments and the stock that repair parts consume) correct,
self-explanatory and consistent in the UI with the modules already reviewed (Reparaciones,
Presupuestos, Cobros). Fourth module of the module-by-module review.

Branches: `review/inventario` in both repos, cut from main after the Cobros deploy (backend 2ffeb38,
frontend 0a6f7ef).

TDD: on (project practice: RED, then GREEN). Runners: backend `./mvnw` (JDK 21), frontend `npx vitest`,
e2e through `scripts/e2e-docker.sh`.

## Module map

- **Endpoints** under `/api/inventario` (`ArticuloController`):
  - `POST /`, `PUT /{id}`, `GET /{id}`, `GET /?q=&page=` (size 20, by nombre), `GET /stock-bajo`,
    `POST /{id}/ajuste`, `DELETE /{id}` (ADMIN only).
  - Every `ArticuloService` method requires `PlanFeature.INVENTARIO` (402 for FREE).
- **Articulo** (V9, checks in V21): nombre 120, descripcion 255, sku 60 (not unique), precio
  numeric(10,2), costo, stock, stock_minimo (all >= 0), activo (never written).
- **Rules:**
  - Stock changes only through `/ajuste` (no negative result) or through repair parts.
  - `PUT` never changes stock; a null `stockMinimo` keeps the old value, and a null precio becomes 0.
  - `DELETE` is hard and answers 409 `ARTICULO_EN_USO` when a repuesto references the article.
  - `stockBajo` = stock <= stockMinimo.
- **Repair parts** (`RepuestoServiceImpl`):
  - Create, edit and delete move stock under pessimistic locks; `STOCK_INSUFICIENTE` with details.
  - The price and name are copied from the article when it is picked; later article edits do not
    touch existing parts.
  - All three are blocked on a closed order (`exigirAbierta`).
- **Frontend:** `pages/InventarioPage.tsx`, `components/ArticuloFormModal.tsx`,
  `components/AjusteStockModal.tsx`, `api/queries/inventario.queries.ts`,
  `api/mutations/inventario.mutations.ts`; on the repair side `components/RepuestoFormModal.tsx` and
  `features/reparaciones/components/RepuestosSection.tsx`.

## Findings (from reading; to confirm hands-on)

- **I1 (high).** Cancelling an order does not return the stock its parts consumed. Afterwards the parts
  are locked, so the stock can only be fixed with a manual adjustment that has no link to the order.
  - CANCELADO is reachable from INGRESADO, EN_DIAGNOSTICO, PRESUPUESTADO and ESPERANDO_REPUESTO.
  - Since Cobros D4 those parts are not charged either, so they are lost.
  - Needs an owner decision.
- **I2 (high).** `RepuestoServiceImpl` has no INVENTARIO plan check. A FREE workshop (or an expired
  PRO) can still post a repair part with `articuloId` and consume stock.
- **I3 (high).** `repuestos.nombre` is VARCHAR(80) and `RepuestoRequestDTO.nombre` has no size limit,
  while an article name can be 120 characters and is copied into the part. A long name ends in a
  database error.
- **I4 (medium).** The adjustment `motivo` is only logged, never stored. There is no history of who
  changed stock, when or why.
- **I5 (medium).** Articles cannot be retired: delete is blocked once used and `activo` is dead code.
- **I6 (medium).** Frontend bounds do not match the backend (name, sku, descripcion and motivo lengths,
  price digits, integer stock and cantidad).
- **I7 (medium).** Clearing "Stock mínimo" on edit silently keeps the old value.
- **I8 (low).** stock 0 with no minimum counts as "stock bajo" on the list and the dashboard.
- **I9 (low).** `formatMoney` drops cents; article prices can carry cents.
- **I10 (UI).** Rules are not visible before the error:
  - Delete of an article in use is offered and only fails afterwards; the dialog stays open
    (unhandled rejection in `InventarioPage.tsx`).
  - A non-admin sees no delete and no reason.
  - An article with 0 stock is selectable in the repair part form, with no "disponible" helper.
  - On FREE the inventory picker disappears without explanation.
  - The confirm text for deleting a part does not say that its stock returns.
- **I11 (UI consistency).** Compared with the reviewed modules:
  - No sort selector and no "solo stock bajo" filter (the endpoint exists).
  - The low stock reason is only in a `title` tooltip, which does not work on touch.
  - "Ajustar stock" uses the same "+" icon as "add".
  - `RepuestosSection` shows the unit price only, and its fallback sum ignores cantidad.

## Decisions

- **D1 (2026-12-15, I1).** Cancelling returns the stock by default, and the user can keep some parts
  out. The cancel dialog lists the parts that came from inventory, each with a "Devolver al stock"
  checkbox ticked by default. The owner: "que tengan la opción pero la lógica sería que vuelva".
  - API: the cancel request may name the parts that do NOT go back; everything else from inventory
    returns. A client that sends nothing returns everything.
  - A returned part stays on the order as a record and is marked as returned, so it is never returned
    twice.
  - ABANDONADO and ENTREGADO keep consuming stock (the work was done and the parts are charged).
- **D2 (2026-12-15, I4).** Add a stock movement history per article. It records each adjustment
  (motivo, who, when) and each movement caused by an order (part added, edited or deleted, stock
  returned on cancel), with the order number. The owner: "es una buena implementación". Volume is low:
  an order moves only a few parts, so each order adds only a few rows.
- **D3 (2026-12-15, I5).** Articles can be archived. An archived article leaves the list and the part
  picker but stays on its orders and in its history. A "Archivados" filter shows them, and they can be
  reactivated. This uses the existing `activo` column.

## Tasks

- [x] T1 Confirm the findings hands-on in the local stack (2026-12-15, local backend, synthetic
  workshop "Taller T6", PRO).
  - I1 confirmed. Article stock 10, a part of 3 on new order 14 left 7. Cancelling the order (charge 0)
    answered 200 and the stock stayed at 7. Deleting the part then answered 409 `REPARACION_CERRADA`.
  - I3 confirmed, milder than read. A 114-character article name copied into a part answers 400
    `VALOR_DEMASIADO_LARGO` ("Uno de los textos es demasiado largo"), so the user cannot tell which
    field. Not a 500.
  - I2 needs a FREE workshop. It is covered by a RED test in T2 instead.
  - The edit form already leaves out CANCELADO, so the UI only cancels through `PATCH /estado`.
- [ ] T2 Backend fixes (TDD).
  - [x] D1 in 249e0c6 (route: delegated writer, 2+ non-trivial files).
    - V51 adds `repuestos.stock_devuelto`; the response of `/api/repuestos` exposes `stockDevuelto`.
    - `PATCH /estado` takes an optional `repuestosSinDevolver`. The PUT to CANCELADO returns
      everything. A bad id, or a list sent for another target state, answers 400
      `REPUESTO_SIN_DEVOLVER_INVALIDO`.
    - RED: `CancelacionDevuelveStockTests` failed 7 of 7 before the change. GREEN: 7 of 7.
    - Full verify: 2079 unit and 748 IT, 0 failures, 10 skipped.
  - [x] Rule fixes in 4e91ea9 (route: delegated writer).
    - I2: a FREE workshop gets 402 when a part would move stock (create with an article, relink, or a
      quantity change). Free-text parts, name or price edits, and deletes stay open.
    - I3: V52 widens `repuestos.nombre` to 120; `@Size` on the part's name (120) and descripcion (255).
    - I7: a PUT without `stockMinimo` stores 0.
    - I8: low stock only when `stockMinimo > 0` (list flag, `/stock-bajo`, dashboard).
    - An adjustment of 0 answers 400 `VALIDACION_FALLIDA`.
    - `enUso` on every article response, computed in one query per page.
    - Search: `_` and `%` were wildcards (verified). It now uses `TextoBusqueda.patron`, which also
      ignores accents.
    - Review R3-null-element-npe fixed: a null id answers 400. R3-put-failed-cancel-untested: nothing
      can fail after the stock return in `actualizar`; the closest failing PUT cancel is tested.
    - RED: `InventarioRevisionTests` 7 failures and 1 error out of 8, and the two null-element tests
      answered 500. GREEN: all pass.
    - Full verify: 2089 unit and 748 IT, 0 failures, 10 skipped.
- **Review of 4e91ea9** (lineage review-97b1519ddb76b315, approved and acknowledged):
  R3-fixed-identities-in-it, a suggestion to use UUID-suffixed workshop identities in
  `InventarioRevisionTests`, is queued after D2.
- [x] T2c D2 stock movement history, backend (fbc25fc; route: delegated writer).
  - V53 `movimientos_stock`: type, signed delta, resulting stock, motivo, order, user with a name
    snapshot, timestamp.
  - `MovimientoStockRecorder` (`Propagation.MANDATORY`) is the only writer, so a failed operation
    leaves no row. Every `setStock(` call records a movement.
  - `GET /api/inventario/{id}/movimientos` returns a page, newest first, gated by INVENTARIO.
    Item fields: id, tipo, delta, stockResultante, motivo, reparacionId, numeroOrden, usuario, fecha.
  - Types: STOCK_INICIAL, AJUSTE, REPUESTO_AGREGADO, REPUESTO_MODIFICADO, REPUESTO_QUITADO,
    DEVUELTO_AL_CANCELAR.
  - RED: `HistorialMovimientosStockTests` failed 9 of 9. GREEN: 9 of 9.
  - Full verify: 2098 unit and 748 IT, 0 failures, 10 skipped.
  - 0d3ddbb: the new table is listed in the account closure inventory (`WorkshopClosureDeletionInventoryIT`
    16/16). `InventarioRevisionTests` now uses UUID emails (review R3-fixed-identities-in-it).
- **Review of fbc25fc** (lineage review-379139a44e95e940, approved and acknowledged): both suggestions
  were fixed in 0703b28.
  - R3-relink-across-orders-attribution: when a part moves to another order, two rows are written, one
    back on the old order and one out on the new order.
  - R3-edit-orderless-part-movement-untested: a test was added. No code change was needed;
    `bloquearReparaciones` returns a LinkedHashMap.
- [x] T2d D3 archive articles, backend (0703b28; route: delegated writer).
  - `POST` / `DELETE /api/inventario/{id}/archivo` archive and reactivate. ADMIN only, idempotent,
    INVENTARIO gate.
  - `GET /api/inventario?archivados=true` lists archived articles; the default lists active ones only.
  - Linking an archived article to a part answers 409 `ARTICULO_ARCHIVADO`. Existing parts keep
    working.
  - The writer found that deleting a part on an order did not delete the row. The order's loaded
    `repuestos` collection (cascade ALL, loaded by `reparacion.calcularTotal()` in `eliminar`)
    re-persisted the part on flush. For an inventory part, the stock was returned anyway, so each
    delete inflated the stock and left the part on the order.
    - **This bug is on main and in production.** It has been there since a451fc5 (2026-08-23,
      "protege totales ya cobrados").
    - Proved with a throwaway probe test on a temporary worktree of main. Deleting a free-text part
      and an inventory part both answered 204, then GET answered 200 instead of 404.
    - An earlier local check had suggested main was fine. It was wrong: the local backend runs with
      devtools and had already hot-reloaded the branch classes.
    - The fix ships with this branch.
  - H2 needed `@OnDelete(CASCADE)` on `MovimientoStock.articulo` to match V53.
  - RED: `ArchivoArticulosTests` failed 7 of 7, and three history tests failed. GREEN: all pass.
  - Full verify: 2109 unit and 748 IT, 0 failures, 10 skipped.
- **Review of 0703b28** (lineage review-3612a35865ee9984, approved and acknowledged):
  - R3-returned-part-delete-unguarded: pinned by a test in 702ac65. After a cancel, deleting or editing a
    returned part answers 409 and the stock stays put (CancelacionDevuelveStockTests 10/10).
  - R3-cancel-lock-after-load: no change. `Repuesto.articulo` is LAZY, and the cancel path only reads
    the article id from the proxy before the `FOR UPDATE` query loads it, so the stock is fresh.
- [x] T3 Frontend fixes and UI consistency (TDD; route: two delegated writers, then inline fixes).
  - af5f6a6, repair side:
    - The cancel dialog lists the inventory parts with "Devolver al stock" ticked and sends the
      unticked ones.
    - RepuestosSection shows the quantity, whether a part came from inventory, and whether its stock
      was returned.
    - RepuestoFormModal shows "Disponible: N", disables articles without stock, explains the PRO
      gate, and matches the backend bounds.
    - The part delete dialog says the stock goes back. `formatMoney` shows cents.
  - 7db9965, Inventario page:
    - Activos / Stock bajo / Archivados view and a sort selector.
    - Visible badges, and actions that say why they are disabled.
    - Archive and reactivate, and a movement history modal.
    - Form bounds match the backend. The delete error path is fixed.
  - c94022f, after a hands-on check in the browser:
    - Fixed column widths, so long names no longer misalign the price and stock.
    - The disabled-action reason shows under the row instead of squeezing it.
    - A cancelled order's parts total reads "Repuestos usados (no se cobran)".
  - Hands-on (local stack, branch code):
    - The history of an article shows its order movements with links.
    - The disabled delete shows its reason.
    - Cancelling order 17 with one part unticked returned only the ticked one ("Devuelto al stock" /
      "No volvió al stock").
  - Checks:
    - tsc, eslint and build OK; vitest 159 files / 1712 tests.
    - Full e2e: 172 passed, 2 failed and 1 flaky. Both failures ran while vitest loaded the machine;
      kanban.spec and list-url-state.spec passed 12/12 when run alone.
    - The full e2e runs again in T4.
- [ ] T4 Full checks, e2e, review, batch push with the owner's go-ahead.
  - Final checks (2026-12-15, machine idle):
    - Backend `./mvnw clean verify -Pit-fast`: 2110 unit and 748 IT, 0 failures, 10 skipped, BUILD
      SUCCESS.
    - Frontend full e2e via Docker: exit 0, 175 passed, no failures, no flaky.
  - Push order: backend first, then frontend.
    - The new frontend calls endpoints and fields only the new backend has (`/archivo`,
      `/movimientos`, `enUso`, `stockDevuelto`).
    - The old frontend works against the new backend: a cancel without the new list returns all the
      stock, and unknown fields are ignored.
  - V51–V53 are fix-forward. After they run, do not roll the backend back past this release.
  - Review of the whole branch up to 657f511 (lineage review-7515989a20303605): approved with no findings,
    acknowledged.

## Next step

T1 (hands-on), then T2 starting with D1.
