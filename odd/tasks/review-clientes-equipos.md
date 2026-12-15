# Module review: Clientes and Equipos

## Objective

Leave customers and their devices correct, self-explanatory and consistent in the UI with the modules
already reviewed (Reparaciones, Presupuestos, Cobros, Inventario). Fifth module of the module-by-module
review.

Branches: `review/clientes-equipos` in both repos, cut from main after the Inventario deploy (backend
ec1581b, frontend c94022f).

TDD: on (project practice: RED, then GREEN). Runners: backend `./mvnw` (JDK 21), frontend `npx vitest`,
e2e through `scripts/e2e-docker.sh`.

## Module map

- **Endpoints:**
  - `/api/clientes`: `POST` (answers 200), `PUT /{id}`, `GET /{id}`, `GET ?q&page&size&sort`
    (default `nombre` asc), and `DELETE /{id}` (ADMIN).
  - `/api/equipos`: `POST` (answers 201), `PUT /{id}`, `GET /{id}`, `GET ?q&tipo&page&size&sort`
    (default `id` desc), `GET /cliente/{clienteId}` (unpaginated), and `DELETE /{id}` (ADMIN).
  - No plan gate.
- **Schema:**
  - clientes (V1/V4): nombre 60, apellido 60 and telefono 20 are required; email 120; direccion 255.
    Uniques: (taller, telefono) and (taller, email).
  - equipos: marca 60 and modelo 60 are required; imei 30, color 40, descripcion 255; `tipo` CHECK
    (V36/V39).
  - FKs are RESTRICT (V17). DTO `@Size` values match the columns.
- **Rules:**
  - A customer with devices cannot be deleted: 409 `CLIENTE_CON_EQUIPOS`.
  - A device with repairs cannot be deleted: 409 `EQUIPO_CON_REPARACIONES`.
  - A duplicate phone on create answers 400 `CLIENTE_TELEFONO_DUPLICADO`.
  - Quick intake (`obtenerOCrearPorTelefono`) reuses a customer by exact phone, or creates one with
    apellido "".
  - Search is accent-insensitive with escaped wildcards. Tenant checks are on every path.
  - There are no cascade collections, so there is no "204 but not deleted" bug like the repair parts.
- **Frontend:**
  - `features/clientes`: `ClientesPage`, `ClienteFormModal`, `ClienteFichaModal`, schemas.
  - `features/equipos`: `EquiposPage` (card grid, tipo select), `EquipoFormModal`,
    `EquipoReparacionesModal`, `tipos.ts`.
  - Mutations reconcile the clientes, equipos and equiposCount caches.

## Findings

Confirmed hands-on on the local stack (2026-12-15) unless marked "from reading".

- **C1 (high, UI).** A refused delete leaves the confirm dialog stuck open.
  - Seen: deleting Ana Pérez, who has 2 devices, showed the 409 toast "No se puede eliminar un
    cliente que tiene equipos…" while the dialog stayed open.
  - Cause: `ClientesPage.tsx:71-76` and `EquiposPage.tsx:70-74` await `mutateAsync` without try/catch,
    so the rejection is unhandled.
  - Inventario catches the rejection and closes the dialog.
- **C2 (high, UI).** Eliminar is offered even when the rule already forbids it.
  - Applies to a customer with devices and to a device with repairs.
  - The rule appears only after the 409. Inventario disables the action up front and shows the reason
    (`aria-disabled` plus `role=status`), with the counts already on the client (`equiposCount`,
    `reparacionesCount`).
  - Non-admins see nothing at all (an empty span or a hidden button). Inventario says "Solo un
    administrador puede…".
- **C3 (medium).** The same phone in another format creates a second customer.
  - Seen: `1140002…` and `11 4000-2…` were both accepted as different customers.
  - Uniqueness and quick intake compare the raw string, so the walk-in flow can split one person's
    history across two records.
- **C4 (medium).** An unknown `sort` answers 500.
  - Seen: `GET /api/clientes?sort=foo,asc` and `GET /api/equipos?sort=foo,asc` both answered 500.
  - Sort is read from the URL, so an edited or stale link breaks the page.
- **C5 (low).** Duplicate-data responses are inconsistent.
  - Seen: a duplicate email answers the generic 409 `DATO_DUPLICADO` ("verificá teléfono o email").
    A duplicate phone answers 400 on create, and 409 `DATO_DUPLICADO` on update (from reading).
  - Emails compare case-sensitively: `CARO…@x.com` was accepted next to `caro…@x.com`.
  - Through the API only, `email: ""` is stored, and a second `""` collides (409). The UI sends null.
- **C6 (medium, UI).** The forms and lists are not yet consistent with Inventario.
  - No `noValidate` on `ClienteFormModal` and `EquipoFormModal`, so native browser bubbles can show
    before the zod messages.
  - The toolbar is `flex-wrap` and the primary button is not full width on mobile. The Clientes
    header stays visible on mobile with empty columns.
  - Abbreviations "Repar." and "N rep.".
  - "+ Agregar equipo" is natively disabled with no reason given.
- **C7 (low).** The copy in `equipos/tipos.ts` mixes voseo with "puedes" and "Complétalos", and both
  "sólo" and "solo".
- **C8 (low).** The delete text does not state the rule ("¿Seguro que querés eliminar a…?").
- **C9 (low, from reading).** A refused delete does not refresh the list, so stale counts stay stale.
- **C10 (low, from reading).** Other gaps:
  - Quick intake ignores a different name when the phone matches, and stores apellido "".
  - The single-item responses carry count fields set to 0.
  - The Excel Clientes sheet has no ORDER BY.

Checked and fine:
- DTO sizes match the columns.
- Tenant isolation holds.
- Wildcard escaping works.
- There is no N+1.
- No Excel formula injection.
- `size` is capped at 2000.

## Decisions

- D1 (owner, 2026-12-15: "1 si mismos dígitos"). Two phones with the same digits are the same customer.
  - Creating or editing a customer with a number already in use, in any format, is refused.
  - Quick intake reuses the existing customer.
  - The phone is still stored as typed.

## Tasks

- [x] T0 Map both repos (two delegated read-only mappers) and probe hands-on.
- [x] T1 Backend fixes (TDD; route: one delegated writer, 2+ non-trivial files). Commit 6840358.
  - V54 adds a non-unique expression index on `(taller_id, regexp_replace(telefono,'[^0-9]','','g'))`
    instead of a stored column, so raw-SQL test fixtures keep working and existing digit-duplicates in
    production do not block the migration.
  - Sort errors are handled globally: an unknown property answers 400 `ORDEN_INVALIDO` only when a
    `sort` param is present.
  - Hands-on: an existing phone in another format gave 409 `CLIENTE_TELEFONO_DUPLICADO`, and
    `sort=foo` gave 400 `ORDEN_INVALIDO`.
  - Known limit: a whitespace-padded email gets 400 from `@Email` before trimming. The UI trims it.
  - C3/D1: match phones by digits.
  - C4: an unknown sort answers 400 `ORDEN_INVALIDO`.
  - C5: 409 `CLIENTE_TELEFONO_DUPLICADO` and `CLIENTE_EMAIL_DUPLICADO`; emails compare case-insensitively;
    blank optional fields become null.
  - C10: order the Excel Clientes sheet.
- [x] T2 Frontend fixes and UI consistency (TDD; route: one delegated writer, in parallel with T1 in the
  other repo). Commits bde53b1, and cd35382 for the e2e.
  - New `config/clientesReglas.ts` and the shared `components/BotonConMotivo.tsx`.
  - The voseo sweep also fixed "sólo" and "puedes" outside these modules (toast, Caja, cobros forms).
  - Hands-on: Ana Pérez's Eliminar is disabled, and pressing it shows the reason. The new-customer form
    shows "Ya hay un cliente con ese teléfono (aunque esté escrito distinto)".
  - C1/C9: a refused delete closes the dialog and refreshes the list.
  - C2/C8: disable delete with a visible reason, admin-only reason, and a delete text that states the rule.
  - C6/C7: noValidate, mobile toolbar and header, no abbreviations, voseo copy, the reason for
    "+ Agregar equipo".
  - New error codes.
- [ ] T3 Full checks, e2e, review, push with the owner's go-ahead.
  - Backend `./mvnw clean verify -Pit-fast`: 2119 unit and 757 IT, 0 failures, 10 skipped, BUILD SUCCESS.
  - Frontend:
    - vitest: 162 files, 1742 tests; tsc, eslint and build OK.
    - Full e2e: 171 passed, 2 failed, 2 flaky.
    - Both failures were `pulido-inicio-clientes` expecting no Eliminar for a non-admin. That was the
      intended change, so the spec now expects it visible and disabled with its reason (6/6 passed).
    - The flaky ones were mobile-webkit kanban and navigation, outside these modules.
  - Push order: backend first (new codes and the 409 for a duplicate phone), then frontend.
  - Review of the backend branch up to f1d2307 (lineage review-712d5c2d0bc9dd69): approved and acknowledged.
    - R3-legacy-dup-update-blocked (warning): fixed in a follow-up commit.
      - Customers saved before the digits rule and the case-insensitive email rule could not be edited
        at all.
      - The update now checks only a changed phone (by digits) or a changed email (ignoring case).
      - Test `legacyDuplicateCanStillBeEditedWhenItsPhoneAndEmailStayTheSame`: RED 409, then GREEN.
    - R3-digits-check-race (suggestion): accepted, no change.
      - Two simultaneous creates with the same digits can both pass, because no DB constraint backs
        the rule.
      - A unique index would fail on existing production duplicates.
      - Quick intake reuses the lowest id, so a race leaves a duplicate record, not a broken one.
  - Review of the branch with the fix, up to 15db359 (lineage review-c18c7c9ae18ea62f): approved and
    acknowledged. Three suggestions, no change:
    - R3-quick-intake-legacy-dup-untested: picking the lowest id among legacy duplicates has no test.
      The query orders by id.
    - R3-digits-index-use-unproven: whether Postgres uses the V54 index for the JPQL lookup is
      unproven. Correctness is unaffected, and customers per workshop are few.
    - R3-raw-property-reference-not-mapped: an unwrapped `PropertyReferenceException` would still be
      a 500. No endpoint uses Specification or Criteria sorting today; checked with rg.
  - After the fix, only the focused tests ran: ClientesEquiposDatosTests 9/9, ErroresConCodigoTests
    10/10, IngresoRapidoDetallesTests 23/23. Run the full verify again before the push.
