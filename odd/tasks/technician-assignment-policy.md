# Technician assignment policy

## Objective and authorization
User approved enforcing the same assignment rule across backend/frontend: only the workshop owner (ADMIN) may assign/change technicians, only active users of that workshop; preserve historical assignments. No roles, commercial policy, migration, remote access, push or deployment changes.

## Design and semantics
- Create without a technician remains unassigned.
- Update omission preserves assignment; explicit null removes it only for ADMIN when assigned.
- Same ID is a no-op, including inactive historical technicians and legacy USER payloads. Null on an already unassigned record is also a no-op.
- Actual assignment changes require authenticated ADMIN and active target from the same workshop. Foreign/missing targets must not disclose tenancy.
- DTO presence tracking cannot be controlled by a client-supplied internal field.
- Frontend USER omits assignment; ADMIN sends only changes, with null for removal. Show active choices while retaining a visible inactive historical selection; loading/errors must not clear it.
- Reuse existing security-state locking as appropriate; no broad concurrency redesign.

## Baselines and workflow
Backend base 066efb84c2aec5c35fc69ef153589e990206f8ab; frontend base d20043b29903654881db7d05809938e800b68106. Branch codex/technician-assignment-policy in both repos, based on preceding catalog work, not main.
Preserve backend dirty odd/tasks/v38-deploy-fixes.md and .atl in both repositories.
TDD ON from explicit prior user/session approval: observed RED, GREEN, then refactor. Manual testing deferred by user, not automated coverage.
Backend Java21 / offline Maven; frontend existing Vitest. No new downloads. RDD globally on; previous decline applied only to V39.
Delivery strategy exception-ok, explicitly accepted by the user for one coherent work-unit commit per repository. Forecast backend 200–300 authored lines, frontend 140–200, plus tracking. Natural independent review units per repository; exact count and any >400 delivery strategy decision required before committing an over-budget feature. No size-only compression or omitted tests.

## Tasks
- [x] B1 Enforce backend assignment and omission/null semantics with HTTP regression tests.
  - Route delegated: preparation spans 4+ files, writer modifies two non-trivial source files plus tests.
  - Acceptance: reject USER assignment/change/removal; active own ADMIN target works; foreign/missing/inactive target rejected; historical same/omitted preserved; spoofed presence cannot bypass; failed requests leave original data unchanged.
  - Checks: focused TechnicianAssignmentTests, IngresoEnriquecidoTests, ReparacionFlowTests using ./mvnw -o -B -Dtest=TechnicianAssignmentTests,IngresoEnriquecidoTests,ReparacionFlowTests test; relevant broad unit gate. PostgreSQL only if required by lock behavior.
  - Rollback: request DTO presence handling, service assignment policy and accompanying tests together; no persisted schema change.
  - Commit/evidence recorded in the handoff below.
- [x] F1 Align selector and submitted payloads with backend policy.
  - Route delegated: two non-trivial source files and component tests.
  - Checks: npx --no-install vitest run src/components/ReparacionFormModal.test.tsx; npm run typecheck; npm run lint; npm test; npm run build.
  - Acceptance: active options only for new selection; historical inactive retained; USER omits; ADMIN unchanged omits/new sends ID/removal sends null; quick creation consistent.
  - Rollback: frontend request type, modal behavior and tests together.
  - Commit/evidence recorded in the handoff below.

## Progress
Implementation and automated verification completed; both work-unit commits saved. User declined backend review for this candidate only; no approval is claimed. Next: read-only reconciliation of remaining product work. No full 47-minute backend integration run by default for this no-schema scope; targeted runtime and broad unit checks determine evidence, manual/live deployment remains pending.

### F1 implemented and committed
- RED observed: 7 failures / 33 passes before source edits. Final focused GREEN 42/42.
- Full final frontend: 1,021 Vitest tests in 113 files + 43 release tests passed; typecheck, lint, build and diff check passed.
- UI sends no tecnicoId for USER or unchanged ADMIN assignments; explicit null removes, changed ID assigns. Historical inactive option retained during loading/errors, disabled for new selection. Quick creation retains existing second-update contract.
- Files: src/components/ReparacionFormModal.tsx, its test, src/types/index.ts. Delta 149 authored lines (143 additions + 6 deletions), committed as d1cf4b3.
- Logs /private/tmp/technician-assignment-proof/frontend-{red,green-final,typecheck,lint,full-test-final,build}.log.
- Existing bundle warning 661.98 kB; publication/artifact checks skipped in local mode; no live browser/manual testing. Native frontend assessment under_budget, no review due.

### B1 implemented and committed
- RED observed: 20 tests, 9 expected failures, zero errors before production edits. Focused GREEN: 20 tests, zero failures/errors/skips.
- Broad offline Maven verify: 8,177 unit tests + 13 PostgreSQL integration tests passed, zero failures/errors/skips; packaging secret-properties guard passed.
- Runner: JAVA_HOME=/Users/leonardorozza/Library/Java/JavaVirtualMachines/corretto-21.0.10/Contents/Home DOCKER_HOST=unix:///Users/leonardorozza/.docker/run/docker.sock ./mvnw -o -B -Ddocker.host=unix:///Users/leonardorozza/.docker/run/docker.sock -Dit.test=TechnicianAssignmentPostgresIT verify.
- Runtime harness repeats all 12 HTTP policy scenarios on PostgreSQL and verifies a deterministic deactivation race using pg_blocking_pids for the exact blocking transaction; after deactivation commits, assignment fails and repair remains intact.
- Production changes only ReparacionRequestDTO and ReparacionServiceImpl; tests TechnicianAssignmentTests and TechnicianAssignmentPostgresIT. Missing/foreign/inactive target shares 404, unauthorized changes fail before business mutations. No migration.
- Logs /private/tmp/technician-assignment-proof/{red,green,broad-and-postgres}.log. Backend source/tests 370 authored lines, four files. Diff check clean; processes finished.
- Complete historical 47-minute integration suite not rerun for this no-schema scope. No manual/browser or deployed verification. Commits and native disposition recorded below.

## Accepted delivery decision
One coherent slicing pass yields backend policy plus its HTTP/PostgreSQL tests (370 authored lines before tracking) and frontend behavior/tests (149). Backend plus this tracking document exceeds 400. Separating the security policy from its tests would produce an incomplete verification unit. Accepted exception-ok for the backend unit, keeping one functional commit per repository; no PR or remote operation implied. User accepted this size exception and local commits; no publication. No review consent is implied by a size exception; V39 decline applies only to V39. Both work units have commits and native disposition recorded below.


## Committed work units and review handoff
- Backend B1 commit 4d78df6522bb4788239f565f72f6d416edbb9779: 427 authored lines including tracking, five files, accepted size exception. Native assessment medium / slice_budget_reached against 066efb84; user declined this candidate review; not approved. Implementation and tests complete locally.
- Frontend F1 commit d1cf4b3745dfaad198d57084a913c9616054a761: 149 authored lines, three files. Native assessment medium / under_budget against d20043b; no review due. Task complete locally.
- Backend native target sha256:9324f6f99c109fbc35b613c22b65855f1a11d67745ea1be94dc12a2fb5d08513, lineage review-3ee04f1f7884cd70. Preflight completed, consent=relay returned consent_required; no reviewers started.
- Only preexisting .atl excluded: inventory sha256:4425697ab74255760bb7c3b87dc13642263a59d4b65cc516abaa19765c94da71. No push, PR, merge or deployment. User declined the exact candidate: native start returned declined_this_candidate. No reviewers ran; global RDD remains unchanged. This documentation closes local tracking, not production validation.
