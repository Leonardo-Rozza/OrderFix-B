# Fixed equipment catalog: Tablet and Joystick

## Objective, problem and authorization
Add TABLET and JOYSTICK consistently to the fixed backend/frontend equipment catalog.
The user approved the fixed catalog, additive V39 migration, dedicated branches, and an explicit size exception for the cohesive backend unit (~550–800 authored lines).
The user reports only test users exist. This does not authorize resets, destructive operations, remote access, push, PRs or deployment.

## Accepted design
- Keep all seven existing categories, OTRO fallback/default and the shared repair workflow.
- Add TABLET and JOYSTICK wire values; Spanish UI labels Tablet and Joystick match existing application language.
- Keep brand/model free-form and serial/IMEI optional. No custom catalogs, new equipment-specific fields, permissions or hierarchy changes.
- V39 changes only ck_equipos_tipo, with no data UPDATE/backfill. Never edit already-versioned V36/V38.
- Accredit exact V39 history/checksum and catalog profiles for legal, private photos, closure and recovery consumers. Preserve V37/V38 historical tests/profiles and fail-closed drift rejection; never use >= version acceptance or learn production hashes.
- Measure migrated/restored recovery fingerprints in both C and en_US.utf8. Do not discard locale or privileges.
- Export Excel labels and ZIP data must include both types. Frontend derives selectors/filters/rendering from the central catalog.
- Deployment order when separately authorized: compatible backend first, frontend second.

## Scope and baseline
Backend: /Volumes/DiscoExtern/Desktop/mvrg-backend at 391dd6330afdc2679afad1a93fbe066b1bc98e72.
Frontend: /Volumes/DiscoExtern/Desktop/mvgr-reparaciones-frontend at eb4e25c887a8ed982ee089ed10fbbd20ccebbcd5.
Branches: codex/tablet-joystick-catalog in each repository, created from these local main revisions.
Preserve pre-existing backend odd/tasks/v38-deploy-fixes.md dirty evidence and .atl/ in both repos; never stage these as part of this feature.

## Workflow and delivery
- TDD ON: retained explicit user approval in this session. Observe RED before production edits, then GREEN and refactor.
- Backend runner: JAVA_HOME=/Users/leonardorozza/Library/Java/JavaVirtualMachines/corretto-21.0.10/Contents/Home, DOCKER_HOST=unix:///Users/leonardorozza/.docker/run/docker.sock, ./mvnw -o -B -Ddocker.host=unix:///Users/leonardorozza/.docker/run/docker.sock.
- Frontend runner: npx --no-install vitest run; Node v24.14.0 available.
- Backend full gate: Maven clean verify. Frontend: npm run typecheck, npm run lint, npm test, npm run build.
- Use isolated local synthetic test databases/containers only; no production or ambient credentials. No new downloads unless separately authorized.
- RDD on (global in both repos): assess committed units against each branch baseline, follow native consent/authority when due. Previous feature approval does not approve this candidate.
- Delivery strategy: exception-ok, explicitly accepted by user after one coherent slicing pass. Backend migration/accreditation cannot safely land separately. Forecast: backend 550–800, frontend 70–120, integrated coverage/evidence up to 80–160 authored lines; not a code-size cap. Do not omit tests or compress code to meet a budget.
- Conventional commits, no attribution. No push or pull requests.

## Tasks and acceptance
- [x] B1 — Add and accredit the backend catalog expansion.
  - Route: delegated writer; mapping and preparation span 4+ files, production edits span 2+ non-trivial files.
  - RED: unknown TABLET/JOYSTICK contract, V39 migration/check/history consumers before fix.
  - Acceptance: create/update/filter both categories; preserve legacy data including restricted workshops; clean and V38->V39 migration; invalid type rejected; exact legal/photo/closure/recovery accreditation after migration and restore; historical targets and drift rejection pass; Excel/ZIP retain types.
  - Checks: focused equipment/export tests, V39 migration/compatibility/recovery tests and full Maven clean verify.
  - Rollback boundary: enum/export, V39 migration/accreditors and associated tests; deployed downgrade/data reclassification is NOT automatic.
  - Commit/RDD: 1d267427eba4df1dd9cc2e91f75263ef9452a5c7; medium / slice_budget_reached; user declined this candidate review.
- [x] F1 — Expose categories consistently across frontend flows.
  - Route: delegated writer; two source files and multiple non-trivial tests.
  - RED: test both values before extending catalog; replace old TABLET-invalid fixture with a truly unsupported type.
  - Acceptance: normal/quick create, edit, filters/URL/cache, labels and access help support both; optional credentials and other fields preserved; OTRO and old categories unchanged.
  - Checks: focused Vitest, typecheck, lint, full tests, build.
  - Rollback boundary: frontend type/config and accompanying tests.
  - Commit/RDD: d20043b29903654881db7d05809938e800b68106; medium / under_budget.
- [x] I1 — Reconcile both contracts and record release readiness.
  - Route: delegated verification if broad; parent consolidates observed evidence.
  - Acceptance: both sides send/accept exact values, export semantics aligned, migration order documented, no unintended historical edits; report every unavailable/failed gate.
  - Checks: integrated local evidence, git diff --check, source status, functional commits and native assessment results.
  - Commit/RDD: evidence belongs with B1/F1; final tracking commit if needed.

## Progress
- Product choice and size exception approved; branches created. Backend B1 and frontend F1 verified locally; backend review declined by the user for this candidate only.
- Running authored delta: frontend 102 committed; backend 434 committed including documentation. Review boundaries remain branch baselines (frontend under budget).
- Next step: inspect remaining functional work; manual/deployment checks deferred by user.

### F1 evidence
- Commit d20043b29903654881db7d05809938e800b68106, 102 authored lines. Native assessment medium / under_budget against eb4e25c; no review due.
- TDD: 13 failed / 56 passed before source edits; final focused run 71 passed. Full frontend 1,012 Vitest tests across 113 files plus 43 release tests passed; typecheck, lint, build and diff check passed.
- Build retains existing 661.32 kB main-chunk warning; production artifact checks explicitly skipped in local mode. No live backend/browser E2E claimed.
- Logs: /private/tmp/catalog-v39-proof/frontend-{red,green-final,typecheck,lint,full-test,build}.log. Types, labels, forms and URL/cache tests cover both categories with OTRO and field preservation unchanged.

### B1 verification evidence
- TDD RED: missing V39 and HTTP 400 instead of 201 for the new values; exact accreditation rejected before implementation. Initial focused GREEN: 28 unit + 122 integration tests, zero failures/errors/skips.
- Full offline Maven clean verify: 8,165 unit tests passed; 2,079 integration tests completed with exactly one failure, zero errors/skips. LegalEditorialCapacityIT still expected V27–V38 SQL placeholders and LIMIT 13. Updated only these expectations to 13 placeholders and LIMIT 14; no capacity budget was relaxed.
- Final scoped verify: 40 unit + 59 integration tests passed, zero failures/errors/skips, BUILD SUCCESS. Includes complete LegalEditorialCapacityIT, LegalV29AcceptanceSchemaVerifierIT and LegalV38CompatibilityIT plus EquipoTipoFlowTests, ExportServiceTest and DeploymentPackagingTest. Packaging secret-properties guard passed. The complete suite was not rerun after this assertion-only correction; do not call the full run green.
- Logs: /private/tmp/catalog-v39-proof/{focused-green,full-verify,final-focused-verify}.log. Runtime harness: isolated PostgreSQL migration/restore tests, both C and en_US.utf8. V39 checksum 636108922; packaged migration SHA256 7b59165019fe2abe1e381a2db3b73190c51b4711ec89abb735daaa6ddf4dc526 matches source.
- Source/test authored delta: 357 lines across 22 files before tracking documentation. Commit and native assessment follow.

### I1 local reconciliation evidence
- Independent read-only reconciliation verified the exact same nine values in frontend catalog, TypeScript, Java enum and SQL CHECK. HTTP normal/quick creation fields, edit omission, OTRO, optional serial/credentials and URL/cache filters remain coherent.
- Excel emits human labels Tablet/Joystick; ZIP preserves uppercase wire values. All 38 historical migrations are byte-identical to the backend baseline. V39 changes only the CHECK, preserving rows and workshop guards.
- Both repositories pass git diff --check. No browser against a live backend, new Docker-image smoke, remote deployment or production verification performed for V39. Backend must deploy before frontend.
- Local reconciliation complete; commits and native disposition recorded below. Deployment validation remains separate.

### Review handoff
- Backend functional commit: 1d267427eba4df1dd9cc2e91f75263ef9452a5c7, 23 files, 434 authored lines including this document; frontend commit d20043b is 102 lines. Accepted exception-ok applies.
- Native backend assessment: medium / slice_budget_reached, review due. Preflight and start with consent=relay returned consent_required. No review actors started and no approval claimed.
- Candidate baseline 391dd6330afdc2679afad1a93fbe066b1bc98e72; target sha256:ab9659bcca09b1950094c85782930b7c375f474bc2b892fe8042b430cac6a4f4; lineage review-f6506d4640a61f82. Only pre-existing .atl files excluded, inventory sha256:4425697ab74255760bb7c3b87dc13642263a59d4b65cc516abaa19765c94da71.
- User explicitly declined review for this candidate; native start returned declined_this_candidate. No reviewers ran; no approval is claimed and the global review switch remains unchanged. This tracking closure records I1 evidence; no push, merge or deployment.
