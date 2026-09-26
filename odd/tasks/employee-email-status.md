# Employee email verification visibility

## Objective and approved scope
Show workshop owners administrative activation and email verification as separate employee states. User approved this focused improvement after the functional audit. Do not change permissions, activation behavior, verification/email sending, invitations, PRO policy or database schema. No remote access, downloads, push, PR, merge or deployment.

## Design
- Add read-only boolean emailVerificado to UsuarioResponseDTO through the existing shared mapper; map Boolean.TRUE.equals to avoid nullable ambiguity.
- Keep existing Activo/Inactivo control. Show Email verificado or Email pendiente de verificación beneath the email with existing layout/tokens; wrap on mobile, no new column/action.
- Frontend accepts optional field during deployment transition: absence is Verificación de email no disponible, never inferred pending. Backend-first deployment recommended when separately authorized.
- Keep existing query refresh behavior; no polling. Activation must not modify verification and clients cannot set verification through the user update request.

## Baselines and delivery
Backend base 0eff94611d73102f8294295250d118b936b848dc; frontend base d1cf4b3745dfaad198d57084a913c9616054a761. Branch codex/employee-email-status in each repo inherits preceding catalog/assignment work.
Preserve pre-existing backend dirty odd/tasks/v38-deploy-fixes.md and .atl in both repositories.
TDD ON from explicit session approval: observe RED, then GREEN/refactor. Tests existing does not establish this mode; retained user approval does. Manual/deployed testing remains deferred.
Delivery strategy ask-on-risk. Forecast backend 50–90, frontend 65–110 authored lines plus tracking, below 400. One coherent functional commit per repository; no prior size exception required. Native RDD globally on, prior declines apply only to prior candidates; assess new committed units against these baselines.

## Tasks
- [x] B1 Add read-only verification status to existing employee responses with API regressions.
  - Route delegated: mapping/preparation spans 4+ files, two non-trivial source files plus tests.
  - Acceptance: create/list/detail/update expose correct persisted verification before/after confirmation; activation independent; no write authority granted for verification; existing role/tenant protections intact.
  - Runner: JAVA_HOME=/Users/leonardorozza/Library/Java/JavaVirtualMachines/corretto-21.0.10/Contents/Home ./mvnw -o -B -Dtest=EmailVerificationAccessTests,RolTests test; broad unit gate ./mvnw -o -B test.
  - Runtime harness: existing HTTP integration-style flow tests using project test DB; no PostgreSQL-specific change or migration, historical full IT suite not needed for this additive response-only scope.
  - Rollback: DTO field, shared mapper and associated test assertions together.
  - Commit/evidence recorded below.
- [x] F1 Display verification independently from activation in employee list.
  - Route delegated: two non-trivial source files plus component tests.
  - Acceptance: all four activation/verification combinations; unknown fallback; existing activation action sends only active; no new verification action; existing responsive layout retained.
  - Runner: npx --no-install vitest run src/pages/UsuariosPage.test.tsx; npm run typecheck; npm run lint; npm test; npm run build.
  - Rollback: optional response type, status presentation and associated tests together.
  - Commit/evidence recorded below.

## Progress
Both units implemented, tested and committed locally. Native assessments are medium / under_budget: no reviewers or consent required for these slices. Functional authored total 146 lines across both repositories including initial tracking. No push, PR, merge or deployment. Next recommended independent work: safe operational signals for unexpected photo/ZIP worker errors, only after authorization. Manual/deployed checks remain pending; local tests do not certify production.

### F1 verified implementation
- RED: six failed / one passed before source edits; GREEN: seven passed. Four activation/verification combinations, unknown fallback, existing refresh and active-only mutations covered.
- Full frontend: 1,027 Vitest tests / 113 files plus 43 release tests passed; typecheck, lint, build and diff check passed.
- Three files: src/types/index.ts, src/pages/UsuariosPage.tsx, src/pages/UsuariosPage.test.tsx; 59 authored lines (57 additions + 2 deletions).
- Existing bundle warning 662.21 kB; production artifact checks skipped in local mode. No manual/visual or deployed integration verification.
- Logs /private/tmp/employee-email-status-proof/frontend-{red,green,typecheck,lint,full-test,build}.log. Commit/native assessment recorded below.

### B1 verified implementation
- RED: 11 tests with one expected failure for missing emailVerificado; GREEN: all 11 passed. Existing email confirmation flow verifies create/list/detail/update before and after confirmation, four activation/verification combinations and harmless attempts to write the response-only state.
- Broad offline Java 21 Maven test: 8,177 tests passed, zero failures/errors/skips, BUILD SUCCESS (1:36). No schema-specific integration suite run; no schema, request, permission or email-flow change.
- Three files: UsuarioResponseDTO.java, UsuarioService.java and EmailVerificationAccessTests.java; 39 authored lines. Diff check passed.
- Logs /private/tmp/employee-email-status-proof/{red,green,broad}.log. All test processes finished.
- F1 commit b58ac95fa9f0e28e295d229b6d2a047fe7c6c9ef, 59 authored lines; native medium / under_budget against d1cf4b3, no review due. Backend commit 0db1250f569fc43cd08581e2e335e436cabf3199, 87 authored lines including documentation; native medium / under_budget against 0eff946, no review due.
