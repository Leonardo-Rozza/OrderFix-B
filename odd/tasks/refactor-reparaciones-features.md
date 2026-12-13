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

- [ ] B1 Clientes → `clientes/` (`http/`, `persistence/`, service, mapper): record DTOs, manual mapper instead
  of MapStruct, concrete service (drop interface + impl), errors stay coded.
- [ ] B2 Equipos → `equipos/` the same way; `Equipo.cliente` LAZY without N+1 (fetch join or entity graph
  where the response needs the client).
- [ ] B3 Reparaciones → `reparaciones/` the same way; `Reparacion.equipo` LAZY without N+1; split
  `ReparacionServiceImpl` by responsibility if it stays over ~300 lines (creation, state changes, queries).
- [ ] B4 Paged lists: `GET /api/reparaciones/equipo/{id}` and `/estado` keep their current response shape;
  if paging would change the shape, add bounded limits instead and record why.
- [ ] B5 Index `(taller_id, estado)` on `reparaciones`, plus any index the queries of these three modules
  need (`EXPLAIN` on PostgreSQL in an IT).
- [ ] B6 Remove MapStruct if no mapper is left; update `CONVENTIONS.md` migration table and README.

### Frontend (route: delegated writer, one at a time)

- [ ] F1 `src/features/clientes`, `src/features/equipos`: api hooks, components, pages, schemas, types.
- [ ] F2 `src/features/reparaciones`: split `ReparacionDetallePage` (1000+ lines), `ReparacionFormModal`
  and `ReparacionesPage` into a container page plus presentational components (< ~300 lines each).
- [ ] F3 Update `CONVENTIONS.md` migration table.

## Checks

- Backend: `./mvnw --batch-mode --no-transfer-progress clean verify -Pit-fast` (JDK 21, Docker running).
- Frontend: `npx tsc -b`, `npx eslint . --ignore-pattern 'release-validation.local/**'`, `npx vitest run`,
  `npm run build`, `scripts/e2e-docker.sh`.

## Progress

2026-12-13: branches created; merged branches deleted in both repos.

## Next step

B1 and F1 in parallel (different repos).
