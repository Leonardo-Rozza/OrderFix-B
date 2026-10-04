# Strict V41 schema compatibility verification

C1 focused verification passed; this is not release or native-review approval. Baseline: `f87997f77529d00230e6cda4366733fc6375151d`.
Root cause: strict readers rejected V41; deleting its history let existing V41 artifacts masquerade as V40. Registration also selected the obsolete preclosure profile.

## Preserved security boundary
- Admit only exact successful, ordered `V41__repair_ready_email.sql`/`-1164692805`/latest history; retain the 16-row rejection sentinel and reject unknown V42.
- Verify all six event columns, five event constraints, repair unique key, three indexes, composite workshop FK/cascade, four RI triggers, owners/ACL/RLS/topology/rules and unexpected triggers.
- Require the V41 event table and named repair key/index absent under every V27–V40 history; retain all frozen historical profiles and migration bytes.
- Four PostgreSQL 16 C/en_US.utf8 migrated/restored profiles accredit nine consumers without preflight DML; restricted legal/photo/profile roles gain no event table/column capabilities.
- Capacity accounting adds exactly one fixed absence SELECT/row/roundtrip, asserted once per gate; graph/DML/locks/time/per-SQL/security limits remain unchanged.

## Executed focused commands and observed results
Archived commands below used isolated Java 21/Maven 3.9.11 offline/synthetic settings; full argv/environment are retained in each phase `command.json`. Do not rerun inside the frozen proof.
```sh
python3 /private/tmp/ordenfix-v41-c1.2b7saguo/run-phase.py 06-focused -Dit.test=LegalV41CompatibilityIT,LegalV38CompatibilityIT,LegalV29AcceptanceSchemaVerifierIT,PostgresMigrationIT,LegalAcceptanceHistoryReaderIT,LegalPrivateRequirementsReadServiceIT,RepairReadyEmailCaptureIT,LegalEditorialCapacityIT,LegalRegistrationSchemaVerifierIT,LegalRegistrationPrivilegeVerifierIT,LegalRegistrationHttpIT,LegalRegistrationServiceIT,LegalV36CompatibilityIT,LegalV37CompatibilityIT,LegalV37RestoreCompatibilityIT,LegalPrivatePhotoOperationsIT,CobroOperationMigrationIT,LegalV29AcceptanceUpgradeIT test-compile failsafe:integration-test failsafe:verify
python3 /private/tmp/ordenfix-v41-c1.2b7saguo/run-phase.py 07-final-green -Dit.test=LegalEditorialCapacityIT,LegalV41CompatibilityIT test-compile failsafe:integration-test failsafe:verify
```
- RED03 before production edits: 40 cases, 2 assertion failures/1 schema error/0 skips, exit 1. Initial Docker/fixture attempts are preserved separately.
- Phase06 retained: 401 cases/18 classes, 1 obsolete capacity assertion (55 vs 54)/0 errors/skips, exit 1; every other class passed.
- Phase07 fresh: 75 cases/2 modified suites, 0 failures/errors/skips, exit 0; full current test compilation. Candidate: 604 main/476 test sources (baseline 603/475).
- Current composite: 401 passing cases/18 classes = 326 unchanged cases/16 classes from phase06 + 75 fresh cases from phase07; no stale XML counted as a new run.

## Evidence, rollback and remaining gates
Evidence root: `/private/tmp/ordenfix-v41-c1.2b7saguo`; `worker-result.json`, `current-candidate-proof-map.json`, `resource-final.json` and `frozen.json` retain commands, XML/log hashes, source identity and preservation evidence.
Candidate manifest SHA-256: `9843c8c262a983ede569e267a189d30113b163dd76fb012d5e53839a8d10d1f0`; patch: `a6a5a3be99f537ba9792e5fefaddf7297d0ca3ed7fd278818ae59b43082b5afa`.
Final07 log SHA-256: `bca6ef0b26d597f83ec53c4c73a586fc227dfe1fc439c1ae879bed3d17e9bb12`; parent integrity report: `107c6c8e7b086891c650f3169e87e58a9bd34bcab6506f3e8065039b17b264cb`.
Rollback the C1 helper, exact-version dispatch and paired fixtures together; retain immutable V41 and prior migration/profile contracts. No original source/resource mutations occurred during snapshot verification.
Pending: C2 recovery accreditation, combined full `clean verify`, all four real browser labs, parent work-unit/native assessment and any required review consent. Functional GREEN confers no native approval.
