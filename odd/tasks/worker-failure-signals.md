# Safe worker failure signals

## Objective and approved scope
Make unexpected failures visible in the private-photo cleanup and ZIP generation scheduler wrappers. User approved this focused operational maintenance item. Preserve retries, persisted states, flags, scheduling cadence, capacity/lease handling and exception propagation outside the existing catches. No migrations, frontend changes, new dependencies, metrics endpoints, remote access, downloads, push or deployment.

## Design and rationale
- Follow the existing closure scheduler logging convention: one static WARN per caught RuntimeException.
- Codes: PRIVATE_PHOTO_CLEANUP_UNEXPECTED_FAILURE and EXPORT_JOB_WORKER_UNEXPECTED_FAILURE.
- No exception object, arguments, message/cause/class, identifiers or provider payload in these events. Clear ambient MDC only around emission and restore it in finally; do not change the service execution context.
- Success, no work and exhausted capacity produce no new signal. Existing next-run behavior remains unchanged; no immediate retry.
- Do not widen catches to lease acquisition/release, key configuration or service-internal expected errors.
- Use existing logging only. Actuator health exists, but no application counter convention was found; counters/alerting integrations remain outside scope.
- Document what the codes mean and how to investigate using existing persisted state/health checks. Do not claim automatic alerts are configured or that absence of this warning proves the worker is healthy.

## Baseline and workflow
Backend base 65df4ad8b37a4e82b3ffe06ec5104f531e7ec4f7; branch codex/worker-failure-signals inherits preceding catalog/assignment/email visibility work. Preserve dirty odd/tasks/v38-deploy-fixes.md and .atl.
TDD ON from explicit session user approval: observed RED before production changes, then GREEN/refactor. Java21 offline Maven, no downloads. Manual/deployed validation remains deferred.
Delivery strategy ask-on-risk; forecast 130–190 authored source/test lines plus operational notes and tracking, below 400. No size-only compression or omitted tests. One coherent work-unit commit with code/tests/docs. RDD globally on; previous declines apply only to prior candidates. Assess committed unit against this baseline.

## Task
- [x] W1 Emit privacy-safe worker failure signals with regressions and operational notes.
  - Route delegated writer: mapping/preparation spans 4+ files; two non-trivial source wrappers and tests.
  - Production: PrivatePhotoConfiguration and ExportJobConfiguration only; operational notes in existing photo/export docs.
  - Acceptance: exactly one distinct WARN per caught exception, no sensitive message/cause/arguments/throwable/MDC; MDC restored even if emission fails; service sees original context; next invocation continues; ZIP releases lease; no extra retries/calls/signals on success, empty work or occupied capacity; existing opt-in/cadence unchanged.
  - Runner: JAVA_HOME=/Users/leonardorozza/Library/Java/JavaVirtualMachines/corretto-21.0.10/Contents/Home ./mvnw -o -B -Dtest=PrivatePhotoConfigurationTest,ExportJobConfigurationTest test; then ./mvnw -o -B test with same Java21.
  - Runtime harness: deterministic wrapper execution with mocked worker dependencies and captured Logback events; no PostgreSQL/provider boundary changed, so provider/DB integration suite is not required for this scope.
  - Rollback: both wrapper emission changes, associated regression tests and operational notes together; no persisted data/schema changes.
  - Commit ee10353ec990eb9f616307a89e323e50230c0107; evidence recorded below.

## Progress
Implementation and automated verification completed and committed locally. Native assessment medium / under_budget against 65df4ad, no review due. Next independent work is deployed readiness/configuration, only when separately authorized. No external alert destination or deployed monitoring is configured by this change.

## Observed implementation and verification
- TDD RED: 15 focused tests, two expected failures for absent signals before source edits. Initial GREEN: 15 passed; final wrapper suites contain 17 passing cases after explicit success/no-work coverage.
- Broad Java21 offline Maven test: 8,184 tests passed, zero failures/errors/skips, BUILD SUCCESS (1:57). Diff check passed; all test processes finished.
- Wrapper capture checks exact static WARN, no arguments/throwable/MDC, service context preserved and restored, next pass continuation and ZIP lease release. Throwing Logback TurboFilter verifies logging RuntimeException cannot cancel subsequent passes; no recursive fallback and Error is not swallowed.
- The emission-only RuntimeException guard preserves the original worker continuity even if logging fails. Operational notes explicitly document best-effort emission and that no warning does not imply healthy/enabled workers.
- Source/tests/operational notes: 270 authored lines across six files. No migrations, frontend changes, dependencies, provider calls, state/retry/cadence/flag changes or monitoring endpoints.
- Logs: /private/tmp/worker-signals-proof/{red,green,broad}.log. No PostgreSQL/provider integration, deployed/manual checks or external alerts configured for this logging-only scope.
- Work-unit commit ee10353ec990eb9f616307a89e323e50230c0107: 310 authored lines including tracking, seven files. Native assessment medium / under_budget, no review due; no approval claimed. No push, PR, merge or deployment. Unrelated dirty V38 tracking and .atl files preserved.
