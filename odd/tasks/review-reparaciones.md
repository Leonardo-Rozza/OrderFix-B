# Module review: Reparaciones, Clientes, Equipos

## Objective

Leave the daily core (repair orders with their clients and devices) correct, consistent with
`CONVENTIONS.md` in both repos, and ready for load. First module of the module-by-module review.

## Branches

- Backend `review/reparaciones`, stacked on `docs/house-rules` → `feat/sliding-session`.
- Frontend `review/reparaciones`, same stack.
- Push order: sliding session, house rules, then this branch.

## How it was tested

Local stack on 2026-12-12: backend on the branch with synthetic env (no secrets file, `MAIL_ENABLED=false`),
PostgreSQL 18.7 in Docker (`ordenfix-review-db`, port 55432), Vite dev on 5173, built-in browser plus API
calls. Two workshops to check isolation.

## Findings

Severity: **B** bug, **U** usability, **C** consistency/maintainability, **L** load, **P** product decision.

| ID | Sev | Finding | Evidence |
| --- | --- | --- | --- |
| F1 | — | Withdrawn: labels are associated (`input.labels` checked in the DOM); the browser tool's tree showed placeholders. | DOM check 2026-12-12 |
| F2 | B | The create form offers every state (Entregado, Cancelado...). Creation runs as ingreso rápido (always INGRESADO) followed by a PUT, which answers 409 for an invalid jump: the order is created but the user sees an error. | `ReparacionFormModal.tsx` two-step submit; PUT INGRESADO→ENTREGADO = 409 |
| F3 | B | The create form was cleared while typing. Root cause: the form was keyed on the raw token, so every sliding-session renewal reset it. | `ReparacionFormModal` key |
| F4 | C | Creation with new client and device takes two requests (ingreso rápido + PUT with the details). A failure in the second leaves a half-filled order, handled with retry state in the modal. | `ReparacionFormModal.tsx:440-475` |
| F5 | B | `fechaIngreso` stays null when the order comes from ingreso rápido, and `fechaEntrega` is never set when the order moves to ENTREGADO. The detail shows "Ingresó el —"; Excel export and the public tracking page read these fields. | DB rows; `ExportService:113,128`, `SeguimientoService:43` |
| F6 | B | A description longer than the column answers 409 "Ya existe un registro con esos datos (verificá teléfono o email)". `ReparacionRequestDTO.descripcionProblema` has no `@Size` (ingreso rápido has 255), and every integrity violation is reported as a duplicate. | PUT with 2000 chars |
| F7 | C | Business errors carry no `code` (409 transition, 409 delete client/device, 400 delete with charges) and the transition message shows raw enum names ("No se puede pasar de INGRESADO a ENTREGADO"). Delete with charges is 400 while the other delete conflicts are 409. | API responses |
| F8 | U | The phone accepts any text ("abc"). Reusing a phone silently attaches the order to the existing client even when the typed name is different. | Ingreso rápido with "Otro Nombre" → `clienteNuevo=false` |
| F9 | U | "Eliminar" is offered on orders that cannot be deleted (with charges): the user confirms and then gets an error, with the dialog still open. The state selector and "Actualizar estado" are shown on terminal states with nothing to choose. | Detail of a delivered order with a charge |
| F10 | B | The bootstrap workshop (`DataLoader`) is created as PRO ACTIVA without paid-through, which the entitlement policy treats as expired: it cannot create repairs. Belongs to the Plans module; noted here because it blocks a fresh install. | `DataLoader:61-64`, `SubscriptionEntitlementPolicy:38-41` |
| F11 | C | Backend layering and MapStruct mappers, `@Data` DTO classes, interface + impl services, eager `@ManyToOne` (`Reparacion.equipo`, `Equipo.cliente`), unpaged lists (`listarPorEquipo`, `listarPorEstado`). | Architecture audit |
| F12 | L | Status filters and counts use `estado` with no `(taller_id, estado)` index; search is `LIKE '%q%'` over several joined columns with no trigram index. | `V1:73`, `ReparacionRepository:47-67` |
| F13 | C | Frontend: giant files (`ReparacionDetallePage` 1043 lines, `ReparacionFormModal` 950, `ReparacionesPage` 779), flat `components/`, ad-hoc retry buttons in `ReparacionesPage`. | Architecture audit |
| F14 | B | A closed order still accepted parts and quotes (total rose after delivery). | POST /api/repuestos on ENTREGADO = 201 |
| P1 | P | A delivered, cancelled or abandoned order can still be edited (price, description). | PUT on ENTREGADO succeeded |
| P2 | P | An order can be delivered with no final price and nothing charged. | PATCH to ENTREGADO with `precioFinal` null |
| P3 | P | Allowed transitions: EN_PROCESO cannot be cancelled; COMPLETADO cannot go back to EN_PROCESO (rework found before delivery). | `TransicionesEstado:32-44` |
| P4 | P | Orders without charges are hard-deleted. | DELETE 204 |

What works well: state transitions are enforced in the backend; isolation between workshops holds on every
endpoint tried (404 for another workshop's order, client, device, WhatsApp link, and for creating an order
on another workshop's device); deleting an order with charges is refused; delete of a client with devices or
a device with orders is refused; the warranty is computed from the delivery conformity; validation focuses
the first invalid field.

Not covered yet in the hands-on pass: board drag and drop, list mode, search and filters, mobile layout,
Clientes and Equipos pages, photos, warranty claim, WhatsApp message.

## Decisions

- P1 (owner, 2026-12-12): closed orders (ENTREGADO, CANCELADO, ABANDONADO) cannot be edited. The edit
  (PUT) and photo changes are refused with a code. Registering or voiding a charge and opening a warranty
  claim stay allowed: a delivered order can still be paid later, and the warranty creates a new order.
- P2 (owner, 2026-12-12): delivering (→ ENTREGADO) requires a final price; 0 is valid (warranty, no
  charge). If a balance is pending, the frontend asks to confirm "Se entrega con $X pendiente" and delivery
  goes ahead: credit is allowed.
- P3 (owner, 2026-12-12): add COMPLETADO → EN_PROCESO (rework before delivery) and EN_PROCESO →
  LISTO_SIN_REPARAR (the client takes the device back unfinished).
- P4 (owner, 2026-12-12): only data-entry mistakes can be deleted: an order in INGRESADO with no charges,
  quotes or parts. Any other order is cancelled and stays in the history.
- UX rule (owner, 2026-12-12): every rule above must be visible and self-explanatory. Disabled actions
  say why (tooltip or inline hint), state options show only what is allowed with a short description, and
  a confirmation explains the consequence in plain words. Simple to use beats feature-rich.

## Tasks

- [x] T1 Product decisions P1–P4 with the owner (see Decisions).
- [x] T2 Backend fixes (route: delegated writer). Commits: `de08667` rules, `1419ce5` one-request creation,
  `7fcd812` error codes and integrity mapping, `d7a8e5c` bootstrap subscription, `061fe12` review warnings
  (photo lock, legacy phones, technician before quota), `a55418c` price on PATCH estado, `e9e4544` parts and
  quotes frozen on closed orders (F14), `ff10fe4` V48 backfill of missing dates.
  Native review: `de08667`..`d7a8e5c` approved and acknowledged in 4 slices (budget forced the split).
  `061fe12`..`ff10fe4` approved and acknowledged. Then `c4aa903` (photo lock order, V48 only from known
  delivery dates, no final price below what was charged) and `441a7a1` (business dates in
  `APP_BUSINESS_ZONE`, default America/Argentina/Buenos_Aires).
- [ ] T3 Backend structure: move Reparaciones, Clientes, Equipos to feature packages; record DTOs and manual
  mappers; lazy associations; paged lists; `(taller_id, estado)` index (F11, F12).
- [x] T4 Frontend fixes (route: delegated writer). Commits: `57a1b70` form reset on token renewal (F3),
  `79567d7` one-request creation, `b784dce` rules explained, `bc66e4a` e2e + phone, `6c9cb6f` delivery in
  one PATCH, `d5ac657` named disabled actions, parts and quotes frozen on closed orders.
  Native review: 4 slices approved and acknowledged. Then `5ad4adf` (allowed-state preselection, legacy
  phones editable on clients, server field errors always shown, closed-order guard tests).
- [ ] T5 Frontend structure: `src/features/{reparaciones,clientes,equipos}`, split giant files (F13).
- [x] T6 Rest of the hands-on pass (2026-12-14, branch `fix/t6-hands-on` in both repos). Local stack: backend
  on the branch against Postgres 18 (`ordenfix-review-db`), Vite on 5173, a synthetic workshop (`Taller T6`,
  six orders) created through `/api/auth/register` and verified in the local DB. Walked: board, list, search,
  detail, complete, deliver (pending-balance confirmation), warranty, Clientes, Equipos, mobile 375px.
  The board has no drag and drop by design (Avanzar / Cambiar estado buttons). Photos not exercised (private
  photo storage is not configured locally).
  Findings and fixes:
  - WhatsApp notice printed the enum ("en estado EN_PROCESO"): plain sentence per state with the workshop
    name (`MensajeWhatsapp`, backend bc99cc6).
  - Search was accent-sensitive in reparaciones, clientes and equipos ("perez" missed "Pérez") and ignored
    order numbers; `%`/`_` acted as wildcards. Fixed with `shared/TextoBusqueda` + `translate()` in the
    queries, H2 and Postgres ITs (backend f70a778). Rechecked by curl against the local Postgres.
  - Frontend (c0095da..4a67e04): top bar "+" icon-only (wrapped at 1280px); toasts below the bars;
    "Sin precio" instead of "$ 0"; pending-balance chip on one line; delivery prefills the final price with
    the estimate (parts are added separately, so the API total would double-count them); Equipos names wrap
    to two lines; Clientes last-visit date on one line; mobile detail badges under the title.
  Owner decision 2026-12-14: "Pendiente de cobro" shows only once the order is finished (COMPLETADO,
  LISTO_SIN_REPARAR or ENTREGADO); an estimate on an open order is not a debt. Excess and "Cobro completo
  registrado" chips still show in any state. Frontend c678320 (full e2e 169 passed before the fixture update;
  the 4 `pulido-inicio-clientes` failures were the expected rule change, fixed by moving its fixture to a
  finished order; rerun of chip specs 60 passed).
  Native review: backend slice 95915fb..d0808d9 granted by the owner, approved and acknowledged
  (review-30e9074c5899401a). Advisories for later: SQL translate() folds only Spanish accents while Java
  strips every combining mark (e.g. "ç" input won't match stored "ç"); no HTTP test for the WhatsApp text
  with the workshop name.
- [x] T7 Full verification in both repos and push (2026-12-14, pushed by Claude with the owner's go-ahead).
  Backend `95915fb..0f60ef6` (CI run 49282982910 green), frontend `fb78052..c678320` (CI run 49282994003
  green). Both deployed: Railway deployment for `0f60ef6` succeeded, `/actuator/health` UP; the site serves
  the new bundle. Not checked in production: screens behind login.

## Checks

Same as `CONVENTIONS.md` in each repo (backend `clean verify -Pit-fast`; frontend `tsc -b`, lint, unit,
build, `scripts/e2e-docker.sh`).

## Progress

2026-12-13, stop for push:
- Backend `clean verify -Pit-fast` at `441a7a1`: 1996 unit, 742 integration, 0 failures (10 skipped,
  pre-existing).
- Frontend at `5ad4adf`: tsc, lint, 1458 unit, build OK. Full Playwright skipped by the owner's choice;
  last full run at `6c9cb6f` (172 passed, 1 known WebKit flaky); specs touched later were not run.
- Deploy order: backend first (V48 migration, new PATCH body, new response fields), then frontend.
- Native review of `c4aa903`..`4bff9e6` and frontend `5ad4adf` approved and acknowledged.
- Known follow-ups: the form's general server-error banner is not cleared when the modal reopens; warranty
  claim date not covered by an HTTP test; DashboardService month start uses the JVM zone; bootstrap workshop trial expires after
  14 days; WhatsApp message uses raw state names; login fields check in the Auth review.

## T6 checks (2026-12-14)

- Backend `clean verify -Pit-fast` at f70a778: 2027 unit, 747 integration, 0 failures (10 skipped,
  pre-existing). New: `TextoBusquedaTest`, `MensajeWhatsappTest`, `BusquedaSinAcentosTests` (H2),
  `BusquedaSinAcentosPostgresIT` (Postgres 18).
- Frontend at 4a67e04: 1559 unit, typecheck, `eslint src`, build OK. Full Docker e2e at c33cab4: 166 passed,
  3 failed, 4 WebKit flaky; the two `pulido-inicio-clientes` failures came from the new inline price span
  (fixed in 4a67e04) and `navigation-mobile` was WebKit; rerun of the affected specs: 22 passed.
- Native review: both slices assessed medium and under the 400-line budget (backend 394, frontend 328),
  so no review was due.

## Next step

Module review closed. Next module: Presupuestos (`odd/tasks/review-presupuestos.md`).
