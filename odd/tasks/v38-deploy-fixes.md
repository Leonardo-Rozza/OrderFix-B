# V38 deployment fixes

## Objective and authorization
Repair the observed V38 startup failure and audited V38/schema and Docker packaging defects.
User authorized local implementation, explicitly on main without creating a branch; no push, remote access or production changes.
Keep unrelated release features and existing .atl files untouched.

## Design and scope
Parenthesize the CASE expression in the PL/pgSQL IF; reproduce the failure before correcting it.
Accredit V38 using actual migrated/restored PostgreSQL catalogs, never permissive or computed-on-production fingerprints.
Update migration expectations and cover V37 -> V38.
Select the main application JAR deterministically and inspect every packaged JAR fail-closed.
No Flyway repair, schema-history edits or production operations.

## Workflow
- TDD: ON, explicitly approved by user on 2026-09-26. Require observed RED -> GREEN -> REFACTOR.
- Runner: Maven wrapper with JAVA_HOME=/Users/leonardorozza/Library/Java/JavaVirtualMachines/corretto-21.0.10/Contents/Home and offline mode (-o).
- Focused candidate: ./mvnw -o -B -Dtest=PostgresMigrationIT,WorkshopProfileErasureIT,LegalV38CompatibilityIT,RecoveryProfileDeletionIT test.
- Full gate: ./mvnw -o -B clean verify.
- Docker daemon currently unavailable; local PostgreSQL 16 is available. Resolve isolated test execution without connecting to existing databases.
- RDD: on, global source. Candidate consent remains separate. Initial assessment unavailable due untracked inventory; native STATUS blocked by sandbox. Reassess committed work units with required permissions.
- Delivery strategy: ask-on-risk. Estimated authored delta 110-220 lines plus this tracking document; reassess actual total before commits.
- Base / initial review boundary: 42ffe98790ac6a36658bba1bea2e39626a3f8ed5.
- Branch exception: user explicitly requests main for these repairs.
- Commits: Conventional Commits without attribution; one per verified work unit. No push.

## Tasks
- [x] T1 — Fix and accredit V38 (focused acceptance checks passed; full-run caveat below).
  - Route: delegated; preparation/mapping covers 4+ files and writer changes 2+ non-trivial files.
  - Acceptance: original migration failure observed; corrected clean migration and V37 upgrade work; real checksum and migrated/restored fingerprints match; focused profile deletion/recovery tests pass.
  - Checks: RED/GREEN regression, schema snapshot, focused Maven tests, restore checks. Record any unavailable checks.
  - Rollback boundary: SQL V38, V38 schema/recovery constants and associated tests; do not alter historical schema profiles.
  - Commit: 97c4bc97ac1d34cfeb2d5d687145d91899b5c961. RDD: medium / under_budget; native assessment observed, no review due yet.
- [x] T2 — Fix and validate deploy packaging (image build and isolated startup verified).
  - Route: delegated; Dockerfile plus behavioral packaging regression tests.
  - Acceptance: deploy artifact is main JAR containing V38; each generated JAR is individually inspected; forbidden configuration or inspection failure aborts packaging.
  - Checks: RED/GREEN packaging regression, full Maven verify, local Docker build if daemon/cache available.
  - Rollback boundary: Docker packaging and accompanying regression tests.
  - Commit: 64cc0112ff45374bba89020d5aa972d5d1442466. RDD: high / granted and approved for committed slice 42ffe987..64cc011; acknowledged.

## Progress and evidence
- Baseline: main at 42ffe987; only pre-existing untracked .atl/.
- Railway log: Flyway finds V38, fails SQLSTATE 42601 at statement starting line 147, position 5726.
- Minimal PostgreSQL 16.15 isolated reproduction: original line 228 fails; parenthesized CASE succeeds. Full migration subsequently passed; see T1 evidence.
- T1 implementation committed locally; verification remains partial.
- Mirror: synchronized by parent after evidence updates.
- Running authored commit delta: 401 including final tracking update; latest functional slice is 77 lines (medium / under_budget).
- Next step: user-directed deployment verification; no push or Railway access authorized. Full-suite rerun after final assertion edits remains unperformed.

### T1 evidence — 2026-09-26
- RED: offline Maven test compilation succeeded; Flyway on isolated PostgreSQL 16.15 reproduced SQLSTATE 42601, position 5726, statement line 147. Log: `/private/tmp/v38-proof/red.log`.
- GREEN: parenthesized CASE; V37 upgrade and clean V1-to-V38 migration plus Flyway validate succeeded. Corrected checksum: `1871846062`. Logs: `/private/tmp/v38-proof/upgrade.log`, `/private/tmp/v38-proof/clean.log`.
- Measured migrated and logical-restored V38 profiles using the existing LegalV38SchemaSnapshot diagnostic, not inferred constants. Raw captures: `/private/tmp/v38-proof/source.log`, `/private/tmp/v38-proof/restored.log`.
- Additional RED: raw tgqual contains database-local row-type OIDs (16397 versus 18099), so the initially measured legal trigger hash rejected an independently created clean database. Refactored only exact V38 history to pg_get_triggerdef; historical V27–V37 fingerprint representation remains unchanged. Independent source/clean/restored trigger hash: `735bef4f4132e612f1448cadf039dc9ac351c377b30d4cc93b5841e22ae36ca1`.
- Recovery V38 fingerprints: migrated `1cb01f032c2149f698f129a0f4e202ef9a7bc7ec6eda852d72f07929cd874790`; restored `c9e66ddf17ecbbb447c00dbe28a817ed4e283292622fbd6713295068b18d86db`.
- `/private/tmp/v38-proof/verify.sh`: all existing LegalV38CompatibilityIT consumer checks passed on upgrade, clean and restored databases; recovery capture format 2 succeeded; three drift mutations per database were rejected, and rollback restored accreditation.
- Existing WorkshopProfileErasureIT methods executed with a temporary local datasource adapter: 17 cases passed, including concurrency, replay, rollback, capacity, overflow and SMTP lease states. Fixed its invalid client fixture after observed NOT NULL failure: apellido is required. This adapter is not the Testcontainers/JUnit integration runner.
- Offline Maven `-Dtest=WorkshopProfileErasureServiceTest,RecoveryCheckpointComparisonTest test`: 13 tests, 0 failures/errors/skips. Log: `/private/tmp/v38-proof/unit-tests.log`.
- Added ProfileErasureMigrationIT regression covering V37 upgrade, re-run with zero pending migrations, and independently allocated clean database accreditation; updated PostgresMigrationIT latest expectation to V38. Both compile, but their Testcontainers runner remains pending because Docker is unavailable.
- Historical check: V37 migration/validation and legal verifier passed. RecoveryReadSchemaPreflight rejected the synthetic V37 schema; cause not attributed (no baseline execution comparison), historical constants were not changed. Log: `/private/tmp/v38-proof/legacy-verify.log`. Do not claim historical recovery is green.
- Full Maven verify/Testcontainers and Docker build remain pending. No production or remote access, migration repair, or history rewrites. Temporary PostgreSQL server stopped after checks; artifacts retained under `/private/tmp/v38-proof/`.
- `git diff --check` passed. T1 remains unchecked because acceptance includes pending/failing checks. Parent committed work unit 97c4bc9; baseline review boundary remains 42ffe987 because assessment is under budget.

### T2 evidence — 2026-09-26
- RED: DeploymentPackagingTest against original Dockerfile ran 12 tests, 11 failures, no errors/skips. Log: `/private/tmp/v38-proof/packaging-red.log`.
- GREEN: Dockerfile now copies the explicitly named main JAR, inspects each archive independently with fail-closed exit handling, and requires V38 inside the main executable artifact. The same 12 tests pass; fixtures cover forbidden config in each artifact, corrupt archives, missing artifacts/main, missing main V38, and filenames with spaces. Log: `/private/tmp/v38-proof/packaging-green.log`.
- Offline `./mvnw -o -B -DskipTests package` succeeded and generated all three JARs. Executing the actual Dockerfile guard against them returned 0; the main JAR includes V38. Log: `/private/tmp/v38-proof/package.log`.
- Full `clean verify` started with JAVA_HOME Corretto 21 and DOCKER_HOST plus docker.host pinned to the known local Unix socket. The local Docker socket became available during execution; Testcontainers confirmed localhost/Docker Desktop. Surefire completed 8,159 tests with zero failures/errors/skips; Failsafe was intentionally interrupted after exposing recovery fingerprint failures (Maven exit 143): partial count 544 tests, 1 failure, 10 errors, no skips; this is not a completed full suite. PostgresMigrationIT (8 tests), ProfileErasureMigrationIT (1 test), and WorkshopProfileErasureIT (17 tests) passed. Log: `/private/tmp/v38-proof/full-verify.log`.
- Local Docker build attempted with cached base images, `DOCKER_BUILDKIT=0`, `--network=none`, and `--pull=false`. It failed before packaging because the parent POM spring-boot-starter-parent:4.0.6 was absent from the builder cache and Maven could not resolve it without network. No download/push or remote deployment. Log: `/private/tmp/v38-proof/docker-build.log`.
- Refactor review: guard regression executes the real Dockerfile RUN block rather than a duplicate implementation; no additional framework or production script required. `git diff --check` passed.
- T2 remains unchecked until full gate/build results are resolved. No T2 commit by writer; parent must mirror these observations. T1 recovery accreditation reopened: Docker locale fingerprints differ from the native PostgreSQL measurements; investigate without relaxing the gate. Failed legacy build container 774f6e75356d removed; test process stop requested after the known failure.

### Follow-up diagnosis and review boundary
- Exact recovery mismatch confirmed: native database locale C versus Docker en_US.utf8. Changing only datcollate/datctype in diagnostic JSON reproduces both original hashes. Do not normalize locale or weaken fail-closed validation.
- Docker migrated V38: ef37da2f3bd9d16c2eda20d7993690902cbceee15207b58f2084a665576f6a72; restored: 0db9029d43baeb2bf4cf001b82b9fca753483165b015434aaf4109d14f2ea2a9. Follow-up implementation pending: add these exact accredited V38 profiles with C/en_US regression and rejection of an unaccredited locale.
- Historical V37 concern resolved: independent en_US.utf8 database matches the existing a9424a71510dc7b894b78a93fdebf81937c33998f996d894e076a1a609f9e964; C is correctly rejected. No V37 change needed. Evidence: /private/tmp/recovery-docker-{catalog,migrated-catalog,legacy-catalog}.json.
- Native RDD assessment: high because packaging regression starts shell processes; review due. Consent granted by user; four native lenses approved, exact acknowledgement completed. Lineage review-a0bf37f91f07efa0; target sha256:c56f14730beb1c65c2d91c3d7cac3efc66a8864b1be959879ee973966737abea; committed candidate 42ffe987..64cc011. Non-blocking recovery accreditation advisories R3/R4 are already authorized follow-up work, not a reason to reopen the approved candidate.
- Both work-unit commits are local on main; no push. All test/build processes and diagnostic containers started for this work are stopped.

- Review boundary advanced to 64cc0112ff45374bba89020d5aa972d5d1442466. T1 locale follow-up retains TDD ON (user), Maven offline Java21 and explicit local Docker socket; preserve locale in the fingerprint and all V37 constants.

### Recovery locale follow-up verification
- Accredited four exact V38 profiles: migrated/restored C and en_US.utf8; locale remains hashed and historical V37 constants are unchanged.
- TDD RED: new locale regression rejected en_US.utf8 before the fix. POSIX proved to be an alias of C, so the negative fixture now uses unaccredited collate=C/ctype=en_US.utf8 and checks both database settings through restore. Final RecoveryProfileDeletionIT: 14 passed.
- Full offline clean verify completed in 45:34: Surefire 8,159 passed; Failsafe 2,057 executed with only two failures, zero errors/skips. Both failures were stale latest-version expectations (37 instead of 38), not historical V37 tests. Log: `/private/tmp/v38-proof/full-verify-final.log`.
- Corrected only the latest-version assertions in LegalAcceptanceHistoryReaderIT and LegalPrivateRequirementsReadServiceIT after their observed RED; preserved all historical-version assertions.
- Final scoped command: `./mvnw -o -B -Dtest=DeploymentPackagingTest -Dit.test=LegalAcceptanceHistoryReaderIT,LegalPrivateRequirementsReadServiceIT,RecoveryProfileDeletionIT,LegalV38CompatibilityIT,WorkshopProfileErasureIT,ProfileErasureMigrationIT verify`, with Java 21 and Docker pinned to the local Unix socket.
- Scoped verify passed: 12 packaging tests, 98 integration tests, no failures/errors/skips, and Maven's packaged-secret guard. Log: `/private/tmp/v38-proof/final-focused-verify.log`. `git diff --check` passed.
- The full suite was not repeated after the two assertion-only fixes; do not label the prior full run green. Docker image build remains blocked by offline builder dependencies. No remote/production changes or push; follow-up commit and memory synchronization remain with the parent.

- Follow-up commit d03fc97ab2f1239346cf43c21eb6002b237cb2d1 passed native assessment medium / under_budget against acknowledged boundary 64cc011. T1 acceptance is complete; T2 image-build check remains pending. No push or production changes.

### Final Docker verification
- User explicitly authorized anonymous public Maven Central dependency downloads for a local build, not remote deployment or credential reuse. Exact Dockerfile at main 391dd63 built successfully with cached base images and --pull=false; no source changes.
- Image ordenfix-backend:v38-local-verified: sha256:28d20b2701f70dc723cd685b57a1fcc90ec699f8a54dcc4fd5f5d95ff659b776; effective appuser UID/GID 999. Main JAR contains source-identical V38 and no forbidden configuration files.
- Isolated startup with a new PostgreSQL 16 database on an internal Docker network passed: 38 migrations, V38 checksum 1871846062 / success=true, zero failed migrations, health/readiness UP. Logs: /private/tmp/v38-proof/docker-build-online.log, docker-smoke-result.log, docker-smoke-flyway.txt and docker-smoke-app.log.
- Negative startup without DEVICE_CREDENTIALS_ENCRYPTION_KEY failed closed; startup with a fresh synthetic 32-byte Base64 key passed. Verify the deployed variable separately when authorized; no production credentials were inspected.
- Temporary containers, PostgreSQL volume and internal network removed; verified image retained. T1/T2 acceptance checks are complete, subject to the documented full-suite rerun caveat. Railway and production remain unverified. This evidence-only tracking update is not committed; source work-unit commits remain unchanged.
