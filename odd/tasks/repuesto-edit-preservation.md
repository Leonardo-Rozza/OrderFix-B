# Preserve inventory on ordinary spare-part edits

## Objective and authorized scope
Fix ordinary spare-part editing so changing name/description/price does not silently reset quantity, detach inventory or return stock. User approved this first audit finding only; public-budget identity and charge idempotency remain separate, unauthorized implementation topics. No migrations, remote access, new downloads, push, PR or deployment.

## Contract and design
- Update with omitted articuloId preserves existing inventory association; an explicit ID or null retains current reassociation/detachment behavior.
- Update with omitted cantidad preserves the value obtained after locking the spare part; explicit positive quantity changes it, and explicit null retains the existing default of 1. Creation defaults remain unchanged.
- Keep reparacionId semantics unchanged, including explicit null for detachment. Do not expand this fix into generic PATCH semantics.
- Use safe Jackson presence markers for article/quantity, ignored and not writable as JSON properties.
- Preserve repair -> spare part -> articles lock ordering, relationship revalidation and financial/stock/tenant invariants. Never replace effective values with a stale frontend snapshot.
- Frontend already correctly omits inventory/quantity during edit; add regression coverage only, no new controls or production behavior. Its tests validate HTTP intent, not persisted stock.

## Baselines and workflow
Backend base a36d8d9b371cc54dc07d0e854414614ae9ffdcf9; frontend base b58ac95fa9f0e28e295d229b6d2a047fe7c6c9ef. Branch codex/repuesto-edit-preservation in both repositories. Preserve dirty backend odd/tasks/v38-deploy-fixes.md and .atl in both repositories.
TDD ON from explicit session approval. Backend must reproduce the real defect RED before production changes; frontend contract tests may already pass because frontend behavior is correct, and must not manufacture a RED.
Delivery strategy ask-on-risk: forecast backend 190–290, frontend 50–90 authored lines plus tracking. Before commits, inspect actual count and resolve a size strategy if over 400; no omissions, minification or artificial splitting to fit. Native RDD on; previous declines concern previous candidates only. No review actors before candidate consent when due.

## Tasks
- [x] B1 Preserve omitted article and quantity in backend updates.
  - Route delegated writer; preparation spans 4+ files and implementation spans two non-trivial source files plus regressions.
  - Acceptance: linked quantity-two text edits preserve quantity/article/stock and total; explicit price changes use preserved quantity; independent omissions and spoofed presence; explicit reassociation/null/default/invalid inputs remain compatible; rejected financial/stock/tenant requests leave data unchanged.
  - Concurrency: an omitted edit waiting for an explicit quantity change must preserve the current locked quantity, not a prior snapshot. Reuse existing PostgreSQL fixture.
  - Runner: Java21 Corretto / offline ./mvnw -o -B -Dtest=ConsistenciaCobroInventarioFlowTests,InventarioStockTests test; same tests with -Dit.test=InventarioConcurrencyIT verify; broad ./mvnw -o -B test. DOCKER_HOST=unix:///Users/leonardorozza/.docker/run/docker.sock for isolated PostgreSQL only.
  - Rollback: DTO presence, update effective-value resolution and corresponding tests together, without schema/data migration.
  - Commit 245c13fcbd924731315a10d2cc1e8a6b1ec1925e; native assessment medium / under_budget, review_due=false (274 authored lines including tracking).
- [x] F1 Protect the existing frontend omission contract with regression tests.
  - Route delegated preparation/writer; coordinated mapping established that only RepuestoFormModal.test.tsx needs editing.
  - Acceptance: linked multiple-quantity fixture edits name/description/price while keeping repair association and omitting article/quantity; general/contextual editing and failed-request retry preserve that intent. No stale snapshot re-send or new inventory edit controls.
  - Runner: npx --no-install vitest run src/components/RepuestoFormModal.test.tsx src/api/mutations/repuestos.mutations.test.tsx; npm run typecheck; npm run lint; npm test; npm run build.
  - Rollback: added frontend regression cases only; production frontend is unchanged.
  - Commit fa9d7bce3f947f66f6c5c65c19962a3ede0f27eb; native assessment medium / under_budget, review_due=false (67 authored lines).

## Progress
Implementation and automated verification completed. Parent inspected source/test diffs and logs. Both work-unit commits and native risk assessments completed; no native review requested or run because both candidates are under budget. Manual/browser/deployed verification remains deferred.

### F1 observed coverage
- Added eight cases using inventory-linked quantity-two fixtures: name/description/price edits and failed-request retry from both general and repair contexts.
- First focused run 19/19 passed without production edits: frontend omission was already correct, so no artificial RED was introduced. Backend owns the observed defect reproduction and persisted stock evidence.
- Full frontend 1,035 Vitest tests / 113 files plus 43 release tests passed; typecheck, lint, build and diff check passed.
- Only src/components/RepuestoFormModal.test.tsx changed, 67 additions, zero deletions. No production frontend changes. Existing 662.21 kB bundle warning; production artifact checks skipped in local mode. No browser/manual verification.
- Logs /private/tmp/repuesto-edit-preservation-proof/frontend-{contract,typecheck,lint,full-test,build}.log.

### B1 observed coverage
- Real RED: 10 focused HTTP tests, four failures before source changes. Initial duplicate fixture emails were corrected before recording the real regression RED.
- GREEN: 10 HTTP tests plus two PostgreSQL concurrency integration tests, zero failures/errors/skips; verify and packaged JAR guard passed.
- Broad final ./mvnw -o -B test: 8,188 tests, zero failures/errors/skips. Full integration suite not rerun; targeted PostgreSQL integration covers this change.
- Concurrent explicit quantity-three update followed by an omitted edit waits on observed database blockers and preserves quantity 3, stock 7, total 4500. Explicit null/reassociation, independent omission, spoofed markers, invalid quantities, tenant rejection and financial rollback covered.
- Backend source/tests: 224 authored lines across four files. Frontend: 67; tracking included in final pre-commit count below the 400-line delivery threshold. No migrations or frontend production changes. Diff check passed.
- Logs /private/tmp/repuesto-preservation-proof/{red,green,broad}.log. Existing dirty V38 document and both .atl directories excluded from commits.

## Delivery and remaining checks
- First work-unit total: backend 274 plus frontend 67 = 341 authored lines. Closure tracking remains below 400. Strategy ask-on-risk retained; no PRs or chain created.
- Native medium candidates remain pending in their slices from the listed baselines, not reviewed/approved. RDD stays enabled; no new consent inferred from earlier declines.
- All planned local checks passed. Full backend integration suite, browser/manual tests, external-provider smoke and deployed verification were not performed for this candidate. Existing frontend chunk warning and local production-artifact skip remain.
- Next product topic is public budget response identity, followed by duplicate manual-charge retry protection; neither implemented in this change. Deployment remains deferred at user request.
