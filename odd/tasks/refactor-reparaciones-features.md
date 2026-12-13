# Refactor: Reparaciones, Clientes, Equipos to the house structure

## Objective

Move the first reviewed module to the structure defined in `CONVENTIONS.md` (both repos) without changing
behavior, so the next modules follow one style. Tasks T3 and T5 of `review-reparaciones.md`.

## Branches

- Backend `refactor/reparaciones-features` from `main` `848c034`.
- Frontend `refactor/reparaciones-features` from `main` `5ad4adf`.

## Constraints

- No behavior change: same endpoints, same JSON field names and shapes, same status codes and error codes.
  The existing test suites are the safety net; tests move with the code and are only edited for package
  or import changes, unless a test asserted an internal detail that the refactor removes.
- Database: only additive index migrations.
- Other modules keep working; they import from the new locations.
- About 400 authored changed lines per commit is a planning heuristic only; moves count little.

## Tasks

### Backend (route: delegated writer, one at a time)

- [x] B1 Clientes → `clientes/` (`http/`, `persistence/`, service, mapper): record DTOs, manual mapper instead
  of MapStruct, concrete service (drop interface + impl), errors stay coded.
- [x] B2 Equipos → `equipos/` the same way; `Equipo.cliente` LAZY without N+1 (fetch join or entity graph
  where the response needs the client).
- [x] B3 Reparaciones → `reparaciones/` the same way; `Reparacion.equipo` LAZY without N+1; split
  `ReparacionServiceImpl` by responsibility if it stays over ~300 lines (creation, state changes, queries).
- [x] B4 Paged lists: `GET /api/reparaciones/equipo/{id}` and `/estado` keep their current response shape;
  if paging would change the shape, add bounded limits instead and record why.
- [x] B5 Index `(taller_id, estado)` on `reparaciones`, plus any index the queries of these three modules
  need (`EXPLAIN` on PostgreSQL in an IT).
- [x] B6 Remove MapStruct if no mapper is left; update `CONVENTIONS.md` migration table and README.

### Frontend (route: delegated writer, one at a time)

- [x] F1 `src/features/clientes`, `src/features/equipos`: api hooks, components, pages, schemas, types.
- [x] F2 `src/features/reparaciones`: split `ReparacionDetallePage` (1000+ lines), `ReparacionFormModal`
  and `ReparacionesPage` into a container page plus presentational components (< ~300 lines each).
- [x] F3 Update `CONVENTIONS.md` migration table.

## Checks

- Backend: `./mvnw --batch-mode --no-transfer-progress clean verify -Pit-fast` (JDK 21, Docker running).
- Frontend: `npx tsc -b`, `npx eslint . --ignore-pattern 'release-validation.local/**'`, `npx vitest run`,
  `npm run build`, `scripts/e2e-docker.sh`.

## Progress

2026-12-13, done, not pushed:
- Backend commits: `1f16727` clientes, `952d092` equipos, `475a4d0` reparaciones (service split into creation,
  edition and query services plus assembler), `0492a3f` query-count test (list: 14→10 statements for 3 rows,
  48→10 for 10 rows), `f7be545` by-equipo and by-estado lists capped at the 200 newest (owner approved the
  order change), `d7b0eab` V49 tenant-first indexes, `9129e25` docs, `d7db754` lazy-path audit and shared
  deletion rule, `e8b6cf1` deterministic index and deletion tests. MapStruct stays only for `RepuestoMapper`.
  `pg_trgm` not enabled (needs production DB permission).
- Frontend commits: `ef33ba4` clientes and equipos, `166f208` reparaciones move, `76e5753` detail split
  (1132→312 lines), `fba8f06` form split (942→303), `903145f` board split (783→189), `c3208d5` docs,
  `819a69b` and `f18c2aa` e2e route mocks by path, `fdb4950` WebKit slow budget.
- Contract check: old and new backend jars on fresh PostgreSQL, 233 calls, no field, null, status or error
  difference; only the expected newest-first order and tie order on non-unique sorts.
- Checks: backend `clean verify -Pit-fast` 2002 unit, 743 integration, 0 failures. Frontend tsc, lint, 1466
  unit, build OK; full Playwright 171 passed, mobile-webkit timing failures that also happen on `main`
  (baseline 170 passed, 1 failed, 2 flaky).
- Native review: every slice approved and acknowledged except the two pure-move frontend commits
  (`ef33ba4`, `166f208`), declined by the owner as too large to review; the oversized backend commit
  `475a4d0` was reviewed as four review-only slices whose combined tree equals the commit.
- Follow-ups: sort by an unknown field and `GET /reparaciones/estado` without the parameter answer 500
  (pre-existing); add `id` as a tie-breaker to list sorts; the index IT accepts either tenant index;
  shared components still used by unmigrated modules stay in `src/components`; clientes and equipos
  import each other through their index.

## Next step

Owner pushes `refactor/reparaciones-features` in both repos (backend first: V49). Then T6 hands-on of the
remaining Reparaciones screens, then the next module (Presupuestos).
