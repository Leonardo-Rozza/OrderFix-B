# Bind public responses to the viewed budget

## Objective and authorized scope
The user approved requiring the public customer to respond only to the current budget they actually viewed. If a workshop creates a replacement, reject the stale response, refresh the displayed proposal and require a new deliberate decision. Serialize concurrent creation, renewal and responses. No schema changes, history deletion, charge idempotency, remote access, downloads, push, PR or deployment.

## Accepted contract
- Keep current approve/reject routes; require a validated positive presupuestoId JSON field. Never fall back to latest pending when identity is absent.
- Both public display and response validation use latest createdAt DESC, id DESC, irrespective of status. A different latest identity yields HTTP 409 and stable code PRESUPUESTO_DESACTUALIZADO without mutating either budget.
- All four budget write paths (create, clone, workshop response, public response) serialize on the existing repair row lock and read budget state after locking. Preserve closure-gate-before-row-lock ordering and tenant/inactive-workshop protections. Avoid stale managed repair state from the initial public lookup.
- Preserve immutable proposal contents per ID, historical pending records and workshop ability to respond to an explicit historical ID. Keep existing expiry/already-responded behavior; no new successful idempotent replay contract.
- Frontend captures the rendered presupuestoId. On stale conflict refresh tracking, explain the change and require a new click; never auto-submit the replacement. Block decisions during refresh or after failed refresh until a successful retry. Preserve ordinary error handling and successful response behavior.

## Workflow and baselines
Backend base 681142cb3969009e185a28303b05c6a6ce495d35; frontend base fa9d7bce3f947f66f6c5c65c19962a3ede0f27eb. Branch codex/public-budget-identity in both repositories. Preserve existing dirty backend odd/tasks/v38-deploy-fixes.md and both .atl directories.
TDD ON from explicit prior session approval: observe relevant RED before production edits, then GREEN and ordinary full checks. RDD enabled; candidate consent separate from implementation. No review actors until native flow authorizes them.
Delivery strategy exception-ok (user explicitly accepted the 634-line combined change and two local work-unit commits). Forecast backend 250–400, frontend 100–180 authored lines plus tracking: likely over 400 combined. Keep two coherent units (backend invariant with tests, frontend contract/reconfirmation with tests); Actual pre-commit count was 390 backend including tracking plus 244 frontend = 634; the accepted exception preserves both coherent units. Do not omit tests, minify, split by file type or shrink artificially to meet the heuristic.

## Tasks
- [x] B1 Enforce budget identity and serialize backend budget writes.
  - Route delegated writer: prior delegated mapping spans 4+ files; source and tests require multiple non-trivial files.
  - Acceptance: stale create/clone identity returns conflict without mutation; latest responded does not revive old pending budget; invalid/missing/foreign IDs and expiry/inactive/closure controls remain safe; deterministic latest ordering; no lost concurrent opposite response.
  - Runtime: existing isolated local PostgreSQL fixture proves creation/renewal vs public decision and workshop/public response races using actual lock barriers, not timing guesses.
  - Runner: Java21 Corretto, offline Maven focused budget/public-closure tests; targeted PostgreSQL IT with local Docker; broad ./mvnw -o -B test. Worker resolves exact existing class names and records commands.
  - Rollback: backend public request contract, lock policy, selection and corresponding tests together; frontend must not ship unsupported payload flow independently.
  - Commit 6baf853e4e50e29d3b76b61a1849d87dd8134c38; native assessment medium / under_budget, review_due=false (390 authored lines including tracking). Verification recorded below.
- [x] F1 Send viewed identity and require deliberate reconfirmation after refresh.
  - Route delegated writer: multiple non-trivial frontend files and related tests.
  - Acceptance: payload exact rendered ID on both actions; stale conflict loads replacement without a second POST; controls blocked during refresh and after refresh error; manual refresh recovers without automatic response; successful response and ordinary errors retained.
  - Runner: npx --no-install vitest run for affected page/mutation tests, npm run typecheck, npm run lint, npm test, npm run build. MSW tests cover HTTP intent; backend owns persisted-state evidence.
  - Rollback: page/mutation/error contract and matching tests together. UI strings follow existing neutral Spanish application copy.
  - Commit 18ca79b0c58046cb55baffab55ee9f302beeb130; native assessment medium / under_budget, review_due=false (244 authored lines). Verification recorded below.

## Progress and next step
Accepted design reconciled against delegated local code mapping. Parent owns this document and full Engram mirror; writers read first and do not edit tracking or commit. Implementation, planned automated verification and both work-unit commits completed. Native assessment classified both candidates medium / under_budget, so no native review was due or performed. Next functional topic is manual-charge retry protection, not authorized in this change. Manual/browser/deployed checks remain deferred.

## Observed verification
- B1 RED: PresupuestoFlowTests 12 cases, eight expected failures before source changes. GREEN: 23 focused cases (PresupuestoFlowTests, PresupuestoProTests, PublicWorkshopClosureTests).
- B1 runtime: ./mvnw -o -B -Dtest=PresupuestoFlowTests,PresupuestoProTests,PublicWorkshopClosureTests -Dit.test=PresupuestoConcurrencyIT,InactiveWorkshopPublicAccessIT verify passed 23 focused plus five PostgreSQL cases and packaging/property guard. Actual pg_blocking_pids graph barriers prove create/clone versus stale response and both workshop/public opposite-response orders.
- B1 broad final ./mvnw -o -B test: 8,196 tests, zero failures/errors/skips. Source/tests total 344 authored lines across nine files, including six-line DTO and 198-line concurrency fixture. Full integration suite not repeated.
- F1 RED: five initial failures, then three additional failures proving 404/429/500 query errors must resume normal handling after successful stale recovery. GREEN final focal 17/17; full 1,046 Vitest plus 43 release tests; typecheck, lint, build and diff check passed.
- F1 source/tests: 244 authored lines across four files. State is scoped by tracking code. Explicit throwOnError:false yields a failed refresh result rather than leaving the UI refreshing after an HTTP error. No automatic replacement POST; manual recovery requires another deliberate decision.
- Parent inspected production/test diffs and output logs. Logs: /private/tmp/public-budget-identity-proof/backend-{red,focused,postgres,broad}.log and frontend-*.log.
- Existing frontend large-chunk warning remains (663.30 kB); production release/artifact checks skipped in local mode. No manual/browser, external provider or deployed checks. No remote operations or running workers.

## Delivery boundary
One honest slicing pass retains two coherent work units in separate repositories: backend contract/locking with all regressions, frontend payload/reconfirmation with all regressions. Aggregate authored source/tests are 588 lines plus this tracking document, exceeding the feature's 400-line heuristic. Further source-versus-test slicing would not be coherent. No tests or readability removed to reduce size. User accepted size:exception for this feature and two local commits. No PR chain or publication authorized. The 634-line first work-unit total is accepted. Native medium slices remain pending from the listed baselines, not reviewed or approved; no candidate consent was required at this size. Remote publication remains unauthorized.
