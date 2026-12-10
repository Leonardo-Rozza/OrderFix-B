# Legal module replacement (option C)

## Objective
Replace the over-engineered `legal/` package (~250 main / ~365 test files, all OFF in production) with a minimal, compliant legal-consent module, and remove its coupling and maintenance tax from the rest of the app.

## Problem
- No `ordenfix.legal.*` flag is set in production: registration stores no acceptance evidence, `GET /api/aceptaciones-legales` is unmapped (UI shows a permanent error, backend answers 500 instead of 404).
- Every non-legal migration (V39–V44) required new `LegalVNN*Schema` classes, fingerprint constants measured on an exact PostgreSQL minor, and heavy compatibility ITs (~1 h CI tier).
- Non-legal features are gated by legal verifiers: account closure/erasure (`LegalV37/V38*Schema.require` in `cuenta/closure`), private photos (legal attestation + dedicated legal pool), recovery preflight fingerprints.
- V29 adds identity-immutability triggers on `users` and `talleres`.

## Decision
Option C (full replacement), chosen by the user on 2026-12-09, before launch while no real evidence exists. Diagnostic summary in this session (2026-12-09).

## Target design (minimal, Ley 25.326)
- Tables: `legal_document` (type TERMS|PRIVACY, version, content, sha256, published_at) and `legal_acceptance` (user, taller, document, accepted_at, ip, user_agent, context), append-only.
- Endpoints: public documents list/detail, account acceptance history, acceptance POST, registration with acceptances; re-acceptance when a newer version exists.
- Publishing via Flyway seed (no editorial CLI). One plain datasource, Flyway as schema truth, no catalog fingerprints, no per-boundary roles.
- Legal texts: none exist yet (only test fixtures). Content decision pending before Phase 3.

## Scope / constraints
- Backend `mvrg-backend` and frontend `mvgr-reparaciones-frontend`, work-unit commits on `main` per repo (user pushes). No PRs.
- Keep account-closure business logic (V33–V38 tables/functions) working; only remove legal gates.
- Before Phase 4 (dropping V27–V30 objects): user confirms `select count(*) from legal_aceptaciones;` is 0 in production.
- Delivery: ask-on-risk; mostly deletions; one commit per task, phases reviewed separately.

## TDD
ON — retained explicit session approval (`odd/tasks/employee-email-status.md:15`). Runner: JAVA_HOME pointing to a Java 21 JDK, `./mvnw -o -B test -Dtest='<Pattern>*Test*' -Dsurefire.failIfNoSpecifiedTests=false`; ITs via `-Pit-fast`. Frontend: `npx vitest run`, `npm run build`.

## Tasks
### Phase 1 — immediate UX
- [x] L1 Backend: unmapped routes return 404 `ApiError` instead of 500 (GlobalExceptionHandler).
- [x] L2 Frontend: `AccountLegalHistory` hides itself when the history endpoint is not available (404), keeps the error state for real failures.
### Phase 2 — decouple (mapping 2026-12-09: legal flags OFF in prod; private photos also unusable in prod because they depend on the legal pool)
- [ ] L3 Remove `LegalV37/V38*Schema.require` gates from `cuenta/closure` (they only fail on SCHEMA_DRIFT; Flyway + ddl-auto=validate remain the guard). Rewrite `WorkshopOperationalDeletionCandidatesTest` without mockStatic; `ProfileErasureMigrationIT` asserts Flyway version instead. Route: delegated writer.
- [ ] L3b `AuthController` registers through `RegistroService` directly (drop `LegalRegistrationHttpBridge` from the controller); add a controller register test; frontend payload unchanged. Route: delegated writer.
- [ ] L6 Account export stub: `aceptaciones_propias.json` = `[]`, no legal reader/documents; refilled from the new module in Phase 3. Route: delegated writer.
- [ ] L5 Recovery preflight keeps server version, session settings and Flyway history checks; drops whole-catalog fingerprints (recovery kept as DR safeguard). Route: delegated writer.
- [ ] L4a Flyway V45: private photos without HMAC columns / attestation table / editorial lock; simple attestation on the photo row. Route: delegated writer.
- [ ] L4b Plain `PrivatePhotoServiceImpl` on the main datasource; port state-machine and deletion ITs; delete `LegalPrivatePhoto*`. Route: delegated writer.
- [ ] L4c Frontend photo upload with a simple attestation checkbox. Route: delegated writer.
Phase 4 notes from mapping: keep or replace `legal_exigir_read_committed()` (used by V30/V35/V37 functions); dropping legal tables drops their V33 guard triggers; remove LEGAL_EVIDENCE/attestation rows from `WorkshopClosureDeletionInventory` and `WorkshopOperationalDeletionIT:833`; replace legal request matchers/entry point used by `SecurityConfig`, `PublicEndpointRateLimitFilter`, `JwtFilter`, `RateLimitProperties` in Phase 3; strip `ordenfix.legal.*` test properties.
### Phase 3 — new minimal module
- [ ] L7 Migration + entities for `legal_document` / `legal_acceptance`, seed first versions.
- [ ] L8 Endpoints + registration consent + re-acceptance.
- [ ] L9 Frontend: registration checkbox with links, legal pages, account history.
### Phase 4 — removal
- [ ] L10 Delete `legal/` package, CLI jar/scripts, heavy CI tier and legal profiles in `pom.xml`.
- [ ] L11 Flyway migration dropping V27–V30 legal objects (incl. V29 identity triggers), after the production count check.
- [ ] L12 Docs: DEPLOY.md, runbooks, operations docs.

## Progress / evidence
- L1 done, backend commit f0e5806. RED: UnmappedRouteErrorTest expected 404 got 500 (unmapped route) and expected 405 got 500 (wrong method; also swallowed by the generic handler). GREEN: handlers for NoResourceFoundException/NoHandlerFoundException (404 ApiError) and HttpRequestMethodNotSupportedException (405 + Allow); 3/3 pass, SecurityHeadersTest and PrivatePhoto* still pass. Unauthenticated unknown /api routes are answered by Spring Security (anyRequest().authenticated()) before routing, unchanged.
- L2 done, frontend commit 2ef52c2 (mvgr-reparaciones-frontend). RED: new 404 test failed (section still rendered). GREEN: component returns null on 404; AccountLegalHistory+accountLegal tests 36/36, full vitest 120 files / 1243 tests pass, npm run build OK.

- Phase 1 native review: medium risk, granted, approved and acknowledged (lineage review-0f706a848104990a). Advisories (non-blocking): 405 test does not assert the full contract; NoHandlerFoundException branch not exercised.

## Engram mirror
Pending: Engram tools unavailable in this session.
