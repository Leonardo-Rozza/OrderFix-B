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
- [x] L3 Remove `LegalV37/V38*Schema.require` gates from `cuenta/closure` (they only fail on SCHEMA_DRIFT; Flyway + ddl-auto=validate remain the guard). Rewrite `WorkshopOperationalDeletionCandidatesTest` without mockStatic; `ProfileErasureMigrationIT` asserts Flyway version instead. Route: delegated writer.
- [x] L3b `AuthController` registers through `RegistroService` directly (drop `LegalRegistrationHttpBridge` from the controller); add a controller register test; frontend payload unchanged. Route: delegated writer.
- [x] L6 Account export stub: `aceptaciones_propias.json` = `[]`, no legal reader/documents; refilled from the new module in Phase 3. Route: delegated writer.
- [x] L5 Recovery preflight keeps server version, session settings and Flyway history checks; drops whole-catalog fingerprints (recovery kept as DR safeguard). Route: delegated writer.
- [x] L4a Flyway V45: private photos without HMAC columns / attestation table / editorial lock; simple attestation on the photo row. Route: delegated writer.
- [x] L4b Plain `PrivatePhotoServiceImpl` on the main datasource; port state-machine and deletion ITs; delete `LegalPrivatePhoto*`. Route: delegated writer.
- [x] L4c Frontend photo upload with a simple attestation checkbox. Route: delegated writer.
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

- L3 done, backend commit 88b7715. RED: rewritten WorkshopOperationalDeletionCandidatesTest (no mockStatic) failed 2/7 while the gate still ran against the mock jdbc. GREEN: 4 `Legal V37/V38 .require` calls removed; closure unit tests 185/185; WorkshopOperationalDeletionIT 50, WorkshopProfileErasureIT 17, ProfileErasureMigrationIT 1 (now asserts flyway version 38 success + `cuenta_cierre_suprimir_perfil_v38` present). The old "schema failure" test became a sanitized database-failure test. Route: delegated writer.
- L3b done, backend commit 876c5ec. RED: new AuthControllerRegisterTest did not compile (controller still took LegalRegistrationHttpBridge). GREEN: AuthController.register binds `@Valid @RequestBody RegisterRequestDto` and calls RegistroService.registrar; keeps 201 + no-store + JSON + no ETag. 3/3 new, RegistroServiceTest 10, AuthTests 8, CuentaTests 6, LegacyRegistrationPostCommitIT 14, LegalRegistrationHttpIT 11 (heavy). Behavior difference vs the bridge flags-off path: parsing is Jackson (lenient: unknown fields and Idempotency-Key ignored; malformed body/validation errors use GlobalExceptionHandler shapes) instead of the strict legal parser/ApiError codes. Frontend plain register payload is unchanged (`/auth/register` with the 5 fields); the consent attempt variant (Idempotency-Key + aceptacionesLegales) is only used when the requirements endpoint reports consent and is ignored by the backend now. Legal tests keep exercising the bridge through a test-only controller (LegalBridgeRegistrationController, never-active profile); LegalRegistrationExceptionHandler is no longer restricted to AuthController.
- L6 done, backend commit 8ad37f2. RED: ExportArtifactCodecTest final-zip test failed (manifest alcance and LEEME still mentioned legal documents). GREEN: WorkshopExportSnapshotService has no legal reader; `datos/aceptaciones_propias.json` is `[]`, no `documentos/*.md`, actor check kept inline; README/alcance texts no longer claim legal history. Export unit tests 110/110; WorkshopExportSnapshotServiceIT 22, ExportHttpIT 18, ExportJobServiceIT 26. Known: legal/**/WorkshopExportLegalSnapshotIT now fails 7/13 (heavy tier) because it asserted the removed behavior; to be deleted with legal/ (a git rm was blocked in this session).
- L5 done, backend commit 7106a9b. RED: RecoveryReadSchemaPreflightTest did not compile (no history verifier). GREEN: preflight = server_version_num >= 160000 + the existing session settings + Flyway history (all rows success, every shipped `db/migration/V*` applied, latest applied == latest shipped); all fingerprint constants, catalog SQL and `fingerprint()` removed; checkpoint format is always CURRENT_FORMAT (the legacy format-1 V37 path is gone). Unit: Recovery* 78/78. Heavy: RecoveryProfileDeletionIT rewritten (19 pass: restore in en_US/C locale, history drift FAILED_ROW/MISSING_LATEST/MISSING_MIDDLE/NEWER_THAN_APPLICATION rejected without writes, session profile), RecoveryCheckpointJarIT 4, WorkshopClosureBackupRecoveryIT 16 (now migrates fully instead of target 37; catalog-drift test removed). Fingerprint evidence recorder lines removed from LegalV43CompatibilityIT.
- Phase 2 note: full `./mvnw -o -B test` is 8894 tests with 14 failures, all in LegalAcceptanceHistoryControllerTest / LegalPrivateRequirementsControllerTest asserting the pre-L1 500 for unmapped routes (now 404/405); not caused by Phase 2, pending a decision (update or delete with legal/).

- Phase 1 native review: medium risk, granted, approved and acknowledged (lineage review-0f706a848104990a). Advisories (non-blocking): 405 test does not assert the full contract; NoHandlerFoundException branch not exercised.
- 23a5bc2: legal controller tests updated to expect 404/405 after L1 (14 stale 500 assertions); both classes green (64 + 42).
- Phase 2 (L3, L3b, L6, L5) native review: high risk, granted, 4 lenses, approved and acknowledged (lineage review-f3544dd49dbef4d9). Non-blocking follow-ups: recovery preflight accepts catalog drift by design (R3-catalog-drift-accepted) and may accept extra unknown history versions (R3-history-extra-versions, RecoveryReadSchemaPreflight:62-73); register error-shape test coverage (R3-register-error-shape); minor test readability notes.
- Known red until Phase 4: heavy-tier `legal/**/WorkshopExportLegalSnapshotIT` (7/13 fail, tests the removed export behavior); deleted with `legal/` in L10.

- L4a done, backend commit 31d7908. RED: new `PrivatePhotosWithoutLegalMigrationIT` failed 5/5 (no `atestacion_confirmada_en`/`idempotency_key`, legal functions still present). GREEN: `V45__fotos_privadas_sin_legal.sql` drops `reparacion_foto_atestaciones` + its guard fn, drops `ct_foto_privada_completa`/`foto_privada_completa_v30`, adds `atestacion_confirmada_en` (backfilled from `confirmado_en`, then NOT NULL) and `idempotency_key` (unique per taller), drops the four HMAC columns and `uk_foto_privada_key`, redefines the V30 insert/update guards without `legal_exigir_lock_editorial_v28`/HMAC columns (`legal_exigir_read_committed()` kept for Phase 4). The backfill runs with `DISABLE TRIGGER USER` around one UPDATE so closure/immutability guards cannot veto it; existing rows survive (asserted). `WorkshopClosureDeletionInventory` no longer counts attestations. ITs: PrivatePhotosWithoutLegalMigrationIT 5, PostgresMigrationIT 8 (now expects V45), WorkshopClosurePreparationIT 20, ExportJobServiceIT 26 (fixtures updated).
- L4b done, backend commit c6288e0. RED: PrivatePhotoControllerTest did not compile against the new DTO/service signatures; new tests written before the port was exercised. GREEN: `PrivatePhotoServiceImpl` + `PrivatePhotoDeletionStore` in `photos/` (JdbcTemplate + DataSourceTransactionManager on the main datasource, REQUIRES_NEW/READ_COMMITTED, 15 s timeout); `POST /cargas-foto` takes `{nombre,mimeType,bytes,sha256,momento,atestacion:{confirmada}}` + UUID `Idempotency-Key` (400 FOTO_INVALIDA, 422 ATESTACION_REQUERIDA, 409 IDEMPOTENCY_KEY_REUTILIZADA); `GET /requisitos-fotos` returns `{atestacionTexto, limites}`. `PrivatePhotoConfiguration` takes the main `DataSource` and optional `photos.private.retention` (default P1825D). Deleted `LegalPrivatePhotoOperations/DeletionStore/Schema`; `LegalV29AcceptanceSchemaVerifier` keeps the V30 legal catalog constant and drops the photo verify call; `LegalV38ProfileErasureSchema.profileSnapshot` drops the photo snapshot. Ported `LegalPrivatePhotoOperationsIT` to `photos/PrivatePhotoServiceImplIT` (35 tests: state machine, leases, deletion receipts, cleanup cursor, closure/export, operational erasure, plus new key/limit/shape tests). Removed legal-only tests that fingerprinted the dropped schema: `LegalV35PhotoDeletionSchemaVerifierIT`, `LegalV36..V38/V41..V44 CompatibilityIT`, `LegalV37RestoreCompatibilityIT`, the V33..V37 schema snapshot tools and `PrivatePhotoBrowserE2E` (legal heavy tier, deleted anyway in L10); legal V29/V33/V34 verifier ITs only lost their photo-schema lines. Legal classes still carrying historic attestation-table fingerprints (`LegalV33ClosureSchema`, `LegalAcceptancePrivilegeVerifier`) are untouched and will reject a V45 database while legal flags are on (they are off in prod; removed in L10). Full `./mvnw -o -B test`: 8897 tests, 0 failures (includes EntregaYFotosTests, the controller/config tests, the 14 legal 404 tests fixed earlier). it-fast ITs: WorkshopOperationalDeletionIT 50, WorkshopProfileErasureIT 17, WorkshopExportSnapshotServiceIT 22, ExportHttpIT 18, ExportJobServiceIT 26, WorkshopClosurePreparationIT 20, PrivatePhotoServiceImplIT 35, PostgresMigrationIT 8. DEPLOY.md and docs/operations/private-photos.md: photos need only `PHOTOS_PRIVATE_ENABLED=true` + `CLOUD_NAME`/`API_KEY`/`API_SECRET` (`PHOTOS_PRIVATE_RETENTION` optional).
- L4c done, frontend commit 4710049. RED: updated repairPhotos/PhotoUploadPanel tests failed 18/22. GREEN: `repairPhotos.ts` schema is `{atestacionTexto, limites}`, payload `{nombre,mimeType,bytes,sha256,momento,atestacion:{confirmada:true}}` with Idempotency-Key; `PhotoUploadPanel` shows one checkbox with the server text and maps ATESTACION_REQUERIDA (refreshes, asks to reconfirm). Full vitest 120 files / 1243 tests, `npm run build` OK.

## Engram mirror
Pending: Engram tools unavailable in this session.
