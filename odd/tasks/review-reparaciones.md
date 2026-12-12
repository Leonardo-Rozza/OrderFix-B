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
| F1 | U | Form inputs are not associated with their labels: screen readers announce the placeholder ("Ej: Juan") instead of "Nombre". Checkboxes are announced as "on". | New repair dialog, accessibility tree |
| F2 | B | The create form offers every state (Entregado, Cancelado...). Creation runs as ingreso rápido (always INGRESADO) followed by a PUT, which answers 409 for an invalid jump: the order is created but the user sees an error. | `ReparacionFormModal.tsx` two-step submit; PUT INGRESADO→ENTREGADO = 409 |
| F3 | B | After the plan-limit dialog ("Ahora no"), the whole form is cleared: everything typed is lost. | One POST 402, then empty form |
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

- [ ] T1 Product decisions P1–P4 with the owner.
- [ ] T2 Backend fixes: F5, F6, F7, F8 (phone format), F10, one-step creation endpoint for F4; tests for each.
- [ ] T3 Backend structure: move Reparaciones, Clientes, Equipos to feature packages; record DTOs and manual
  mappers; lazy associations; paged lists; `(taller_id, estado)` index (F11, F12).
- [ ] T4 Frontend fixes: F1, F2, F3, F9, single-request creation (F4), error handling by `code`.
- [ ] T5 Frontend structure: move to `src/features/{reparaciones,clientes,equipos}`, split the giant files
  into container and presentational components (F13).
- [ ] T6 Rest of the hands-on pass (list above).
- [ ] T7 Full verification in both repos, then hand off for push.

## Checks

Same as `CONVENTIONS.md` in each repo (backend `clean verify -Pit-fast`; frontend `tsc -b`, lint, unit,
build, `scripts/e2e-docker.sh`).

## Progress

Hands-on pass 1 done (2026-12-12). Waiting on P1–P4.
