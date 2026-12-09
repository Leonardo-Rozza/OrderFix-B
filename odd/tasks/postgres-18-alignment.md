# PostgreSQL 18.7 alignment

## Objective and approved scope
Production (Railway) runs `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+5) on x86_64-pc-linux-gnu`, but every
Testcontainers IT ran `postgres:16-alpine` (pinned to 16.14 by the preceding CI-split work). Align the test
platform with production, fix 18.x behavior differences, recapture every recovery/legal catalog fingerprint
on 18.7 from real catalog evidence, and document a production version policy in `DEPLOY.md`.

Constraints: never wildcard, generically normalize, or drop ACL/schema/history drift checks; V44 stays
non-accredited for recovery; nothing pushed (the user pushes `main`); conventional commits without AI
attribution lines; Docker pulls only with explicit user approval.

## Decisions
- 2026-12-08, user: pull `postgres:18.7` approved. Pulled digest
  `sha256:64c8b0d31e4ab6ea665e8426ea406a94bf52de3c05b3a4a8bf713704eefa9328`; `postgres --version` reports
  `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+5)`, glibc `2.41-12+deb13u5`, Debian 13.8 (identical package build to
  production; local host is arm64, production x86_64, which does not enter any fingerprinted catalog value).
- 2026-12-08, user: PG18.7 REPLACES PG16 as the only accredited platform. Major gates move to 18, every
  fingerprint is recaptured on 18.7 and PG16 constants are removed (a PG16 server fails closed).
- 2026-12-08, user (relayed by the parent session): Railway data is test-only and may be wiped; no data
  migration, `pg_upgrade` path or backward compatibility with existing production rows is needed. The user
  pins the Railway Postgres image to the exact `18.7` tag themselves.
- Debian (not Alpine) image so glibc collations and `datcollversion` match production.
- The tag lives in one constant, `src/test/java/.../TestPostgres.java` (`IMAGE = "postgres:18.7"`).

## Findings
- Before this change production already failed closed on PG18: `RecoveryReadSchemaPreflight` requires
  `server_version_num BETWEEN 160000 AND 169999` and reads `pg_database.daticulocale` /
  `pg_collation.colliculocale` (renamed `datlocale` / `colllocale` in PG17), and
  `LegalEditorialSchemaVerifier` / `LegalV27ImportSchemaVerifier` reject `serverVersionNum / 10_000 != 16`.

## Workflow
- Base: `main` 6ce92c2 (includes 1be5310 16.14 pin and 6ce92c2 CI split into `ci.yml` `-Pit-fast` and
  `ci-heavy.yml` `-Pit-heavy`).
- TDD: not configured for this work; ordinary functional checks (the full suite is the oracle).
- Runner: `JAVA_HOME=/Users/leonardorozza/Library/Java/JavaVirtualMachines/corretto-21.0.10/Contents/Home ./mvnw -o -B clean verify`
  (`-Pit-fast` / `-Pit-heavy` to split).
- Delivery strategy: ask-on-risk. Forecast: ~160 mechanical test-file edits (one line + import each),
  verifier gate/constant recapture, DEPLOY.md policy.
- Engram mirror `odd/postgres-18-alignment/tasks`: PENDING (Engram tools unavailable in this session).

## Tasks
- [x] P1 Centralize the test image in `TestPostgres.IMAGE` (156 files, 160 literals, scripted rewrite),
  behavior-preserving at `postgres:16.14-alpine`. Route: inline scripted mechanical edit.
  Commit 7a9d892; test-compile green (the tag is unchanged, so the parent's 16.14 verification stands).
- [x] P2 Baseline full suite on 18.7 (before any verifier change). Route: inline run; mapping of capture
  tooling delegated to one read-only explorer (4+ files).
- [x] P3 Move version gates to PG18 and fix PG17+ catalog column renames (`datlocale`, `colllocale`). Route: inline.
- [x] P4 Recapture recovery and legal fingerprints on 18.7 with the project's snapshot tooling; record evidence.
  Route: delegated writer (2+ non-trivial files); parent applied the approved `pg_attver` exclusion and reviewed the diff.
- [x] P5 Fix remaining 18.x behavior differences found by the suite: V44 `attstattarget IS NULL`, V44 owner ACL with
  `MAINTAIN`, five PG-major assertions, `LegalEditorialCapacityIT` read budgets (+116 NOT NULL rows). Route: inline.
- [x] P6 Document the PostgreSQL version policy in `DEPLOY.md` (pin Railway to 18.7). Route: inline.
- [x] P7 Full `clean verify` green on 18.7 (rebased onto `main` 32fba7b; see evidence: one transient connection error, class re-run green).

## Evidence
### P2 baseline on postgres:18.7 (2026-12-08, 20:36 min, `-Dmaven.test.failure.ignore=true`)
- Surefire: 8,793 tests, 0 failures/errors.
- Failsafe: 1,462 ITs, 119 failures, 359 errors, 13 skipped. Every failing class is under `legal/**`,
  `cuenta/recovery/**`, `cuenta/closure/**`, `cuenta/export/**` or `ProfileErasureMigrationIT`.
- Non-legal failures trace to the legal fail-closed verifiers (e.g. `ProfileErasureMigrationIT`:
  "La base no posee el schema legal V27 editorial exacto requerido."; export jobs stay `QUEUED` /
  `UNAVAILABLE` because the export snapshot accredits the legal schema). No business IT outside those
  areas failed, so no migration or SQL behavior difference was observed outside catalog accreditation.
- Main catalog change on 18: `NOT NULL` is stored as `pg_constraint` rows (`contype='n'`). They are real,
  named schema objects and stay in every fingerprint (no filtering or normalization).

### P4 fingerprint recapture on postgres:18.7
Raw captures (not committed): `/private/tmp/claude-501/s/754374431390/scratchpad/captures/` (`snapshots.log`, `snapshots2.log`,
`probe_v41_44.log`, `run6.log` recovery prints, `recovery/` measurement dir, `run*.log`).

Stability proof after excluding the `pg_attver=<N>` option from the hashed `attoptions` (coordinator-applied expression):
`LegalV33ClosureSchema.snapshot` migrated to V33 in databases `db_a`, `restore_source_longer_name` and `x` returns the same
`4a22ee7c0e4f545c922474f2db3fa10bea35a54e1869d5a4ed2c32662d40ac92` (before: `c3da9058...`/`b95a634c...`/`ae990186...`/`1889dd29...`).

Recaptured (command: `-Dtest=LegalV33SchemaSnapshot,...V38SchemaSnapshot,LegalV37RestoreSchemaSnapshot` surefire, plus temporary
probes for V30/V41..V44 that were deleted; recovery via `RecoveryProfileDeletionIT` prints and failure values,
`WorkshopClosureBackupRecoveryIT#portableReadProfilesSurviveLogicalRestore`). Causes: NOT NULL `contype='n'` rows (constraint counts),
`:varreturningtype` in `tgqual` node text (V27 trigger hashes), `attoptions` filter; nothing else surprising.
- V27 import/editorial, V28, V29, V30-32 legal + photo, V33-V37 legal and photo catalogs: see the previous list (constraints
  97->180, 130->246, 75->141, 96->200, 100->206 rows).
- Deltas (`Legal V33/V34/V35/V37`): V33 `4a22ee7c...`; V34 base `0853b011...`, confirmed `386eb44f...`; V35 base `4b805f74...`, deletion `a8e17f00...`;
  V37 base `26eea056...`, V35 `ffbefd70...`, V37 `6c17e904...`. Restored V37 tuple (`LegalRestoredV37Catalogs`): `497e46b8...`, `da15e442...`, `ffbefd70...`,
  `6c17e904...`, photo `07d3255f...`; restored import/editorial/legal 180/246/206 rows.
- `LegalV38ProfileErasureSchema` MIGRATED/RESTORED (V38) and MIGRATED_V43/RESTORED_V43 tuples (V43 closure33/34: migrated `93c0fb4c...`/`861b5579...`,
  restored `2da178dc...`/`74c837f6...`; erasure38 `4c39617e...`).
- `LegalRegistrationSchemaVerifier`: constraints 3->8 (`ba33af82...`) for EXPECTED/V33/V34; V43 5->10 (`589a1a42...`); columns/trigger hashes unchanged.
- V39 check text: unchanged (identical deparse on 18.7). V40 query: unchanged. V41 `33d507f5...`/`5cdc0819...`, V42 `a3470a2f...`/`e6be71a8...`,
  V43 metadata `a108427d...`/`d2e03328...`. `LegalV44EmailAdmissionSchema` expected constraints now list the four real `NOT NULL` rows.
- Recovery (`RecoveryReadSchemaPreflight`): V37 `537fbd86...`/`967bcb9e...`; V38 en_US `ef470f0b...`/`20ccb8a1...`, C `0b005f1b...`/`d0bd30f9...`;
  V39..V43 en_US and C, plus V43 en_US datcollversion NULL (`c98adfb1...`/`9145a751...`); all PG16 values removed. `WorkshopClosureBackupRecoveryIT`
  V37 copies updated; `replacements == 52` observed unchanged on 18.7. Test diagnostics: V38 locale test now prints `RECOVERY_V38_<locale>_...`.
- `datcollversion` on 18.7: en_US.utf8 databases `2.41` (glibc 2.41), template1/postgres also `2.41`; C locale `NULL`.

RESOLVED (parent, P5): `LegalV44EmailAdmissionSchema` (the head schema, V44) hard-coded `a.attstattarget=-1`, but PostgreSQL 17+ stores
the default statistics target as NULL (confirmed on 18.7, and `SET STATISTICS -1` also resets to NULL). Every test accrediting the latest
schema failed with "schema legal V27 editorial exacto". Fixed with the exact equivalent `a.attstattarget IS NULL` (same class as the
`datlocale`/`colllocale` PG17 renames); any explicit statistics target still fails closed. It was the only `attstattarget` reference in `src`.

First full `clean verify` after P4 (2026-12-08, 49:23 min): surefire green; failsafe 1,930 ITs, 22 failures, 70 errors. Root causes:
- `LegalV44EmailAdmissionSchema` ACL check hard-coded 14 owner privileges (2 tables x 7). PostgreSQL 17+ adds `MAINTAIN` to the
  owner default ACL (probe on 18.7: `acldefault('r',10)` = `{postgres=arwdDxtm/postgres}`), so 18.7 has 16. Fixed to `count(*)=16`,
  `count(DISTINCT (c.oid,privilege_type))=16` (stricter than before: exactly eight distinct owner privileges per table) and
  `'MAINTAIN'` in the allowed list. It is the only hard-coded privilege list; every other ACL check hashes the real tuples (recaptured).
  All 38 failing legal ITs threw at this check; the Workshop closure/erasure/operational-deletion and export failures were downstream
  (their services map the verifier exception to `Rejected` / `UNAVAILABLE`): targeted re-run of `WorkshopOperationalDeletionIT`,
  `WorkshopProfileErasureIT`, `ExportJobServiceIT`, `WorkshopExportSnapshotServiceIT`, `WorkshopExportLegalSnapshotIT`,
  `WorkshopClosureHttpIT`, `ExportHttpIT`, `LegalAcceptanceHistoryReaderIT`, `LegalRegistrationHttpIT`: 184 tests, 0 failures.
- Five legal ITs asserted `server_version_num / 10000 == 16` (`LegalManifestImportCapacityIT`, `LegalEditorialCapacityIT`,
  `Legal{PublicDocument,PublicRequirements,PrivateRequirements}PrivilegeVerifierIT`); now 18.

Second full `clean verify` (2026-12-08, 1:15 h): surefire 8,793 / 0; failsafe 2,533 ITs, 1 failure, 13 skipped. The failure was
`LegalEditorialCapacityIT` read budgets. Measured on 18.7 (temporary prints, reverted): readiness 11,641->11,757, plan
36,047->36,163, apply 68,653->68,769, sentinel 11,689->11,805, `schema-constraints` family 130->246: each exactly +116 (one V27
editorial constraint inventory per schema preflight). Round trips, SELECT/DML/lock/TX counts and per-SQL repetition are unchanged.
Budgets updated with a comment; `./mvnw -o -B verify -Dtest=NONE -Dit.test=LegalEditorialCapacityIT`: 1 test, 0 failures.

### Blocker: volatile `pg_attver` attribute option (verified by the parent, 2026-12-08)
- On `postgres:18.7` (`postgresql-18 18.7-1.pgdg13+5`), every new column gets
  `pg_attribute.attoptions = {pg_attver=<N>}`; ~1,518 of 3,161 bootstrap catalog attributes carry it too.
- N is assigned at column creation and stored: it differs per table inside one database
  (`t1` 24696432, `t2` 24740312), differs per database, and is unchanged after a server restart. The values
  look like WAL positions. `pg_restore` therefore produces new values, and production values are unknowable.
- Catalog SQL that hashes `a.attoptions` verbatim (V33/V34/V35/V37/V38 deltas, V41/V42/V43, registration,
  `RecoveryReadSchemaPreflight`) cannot be frozen on this platform. Accreditation needs a decision: a SQL change
  that excludes exactly the `pg_attver` key (all other options still hashed) or a different image.
- 2026-12-08, user decision: exclude exactly the `pg_attver` key before hashing. Implemented as one identical
  expression at every `a.attoptions` site (11 main/test SQL sites plus the V44 `IS NULL` admission check):
  `(SELECT array_agg(opt ORDER BY ord) FROM unnest(a.attoptions) WITH ORDINALITY attopt(opt,ord) WHERE opt !~ '^pg_attver=[0-9]+$')`.
  Only well-formed numeric stamps are dropped; every other option (and any malformed `pg_attver`) still
  changes the hash; order is preserved; a stamp-only column yields NULL exactly like stock PostgreSQL.
  Probe on 18.7: `{pg_attver=24696432}` -> NULL; `{pg_attver=24696432,n_distinct=5}` -> `{n_distinct=5}`.

### P7 final verification on the branch rebased onto `main` 32fba7b (2026-12-09)
- Rebase: 7a9d892/9c03d98 -> 817eb2a/278ad95 plus docs; no conflicts. `main` adds no migration and does not touch the verifiers;
  no hard-coded test image or PG16 version assertion remains.
- Production precondition reproduced: `LegalAcceptanceHistoryHttpIT` on `main` production code with only the test image set to 18.7
  fails in schema accreditation ("La base no posee el schema legal V27 editorial exacto requerido"). On this branch
  `LegalAcceptanceHistoryHttpIT` + `LegalAcceptanceHistoryReaderIT`: 68 tests, 0 failures.
- `./mvnw -o -B clean verify` (1:04 h): surefire 8,881 / 0. Failsafe 2,479 run, 0 failures, 1 error, 13 skipped. The error:
  `LegalV33ClosureSchemaVerifierIT.migrate` could not open its first JDBC connection (`PSQLException` in
  `ConnectionFactoryImpl.enableSSL` during connection setup, before Flyway ran). Re-run alone
  (`-Dit.test=LegalV33ClosureSchemaVerifierIT`): 55 tests, 0 failures. Treated as a transient container connection failure; not a
  catalog or behavior difference.
- Review: native RDD candidate assessed `high` (183 files, 1,234 lines); the user declined review for this candidate.
- Production note (not fixed here): with `ordenfix.legal.account-read.enabled` unset the history controller is not registered and an
  unmapped route reaches the global `Exception` handler (500). With the flag on, a verifier failure maps to 503, and main's
  constructor-time accreditation would reject 18.7 at startup.
