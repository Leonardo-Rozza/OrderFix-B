# Strict V41 recovery compatibility

C2 adds measured PostgreSQL 16 V41 recovery accreditation and a V41-only ordered/latest-history guard. The isolated candidate is focused-verified, not deployed or natively approved. Backend baseline: `fe1bec771559988cb9c890779a5d2a498c3e103e`.

## Exact whole-public profiles

The unchanged recovery protocol and catalog SQL were captured independently on cached PostgreSQL 16.14. Raw catalogs, locale/version/history metadata and independent Python SHA-256 recomputation are retained in `/private/tmp/ordenfix-v41-c2.on4bk2oc/measurements`.

| Locale | Migrated | Logically restored |
|---|---|---|
| C | `83043b739069962e45be35db5ee257c12787af1ffc19be079b43f2838d81b16c` | `9b125b89a9cbb21597487488cafb046d542d47d222a399927d3db91d57fd0356` |
| en_US.utf8 | `8db5933a7aee0567cada4c0a742a6cd059efbd3b53b960ab4a352372c2185bcc` | `baa6ff8993c4e1c87fd3211aa9a631f99676ca672764118e2ddbc96877c39547` |

These are complete recovery catalogs, not the narrower C1 legal-delta fingerprints. Mixed C/en_US.utf8 databases remain unsupported.

## Guard and preservation

- Only a matched V41 fingerprint invokes the fixed history query. It includes admitted versions 27–41 or ranks at/after first V27, orders by installed rank and limits the evidence to 16 rows for 15 expected versions. The exact logical sequence and V41 latest status are mandatory; ranks need not be contiguous.
- Rank-only reorder, V41 moved earlier and V26 moved latest reject even though the historical fingerprint intentionally excludes physical ranks. Query failures retain sanitized rejection without SQL/cause leakage.
- V37–V40 constants, fingerprint SQL/protocol, historical dispatch and migrations are unchanged. Legacy profiles do not gain a new ordering guarantee. Checkpoint format 2, fields, privileges, error policy and retry behavior are unchanged.
- The four-profile observer sees exactly three preflight reads (session, whole catalog, history), no DML, in a read-only repeatable-read transaction. Capture/rejection preserve physical row versions. Restricted readers gain no event privileges.

## Observed verification

Proof root: `/private/tmp/ordenfix-v41-c2.on4bk2oc`. Each phase retains exact command/environment, source manifests, exit, immutable log and fresh XML reports.

| Phase | Observed result |
|---|---|
| 01 initial RED, unchanged production | 3 cases, 2 assertion failures, no errors/skips, exit 1 |
| 02 constants-only rank RED | 12 assertion failures, no errors/skips, exit 1 |
| 03 independently isolated order/latest RED | 12 assertion failures, no errors/skips, exit 1 |
| 04 history-query sanitization RED | 1 assertion failure, no errors/skips, exit 1 |
| 05 first focused GREEN | 139 cases, no failures/errors/skips, exit 0 |
| 06 final focused GREEN | 143 cases: 71 unit + 72 integration, no failures/errors/skips, exit 0 |

Final command tail: `-Dtest=Recovery*Test -Dit.test=RecoveryProfileDeletionIT,WorkshopClosureBackupRecoveryIT,RecoveryCheckpointJarIT package failsafe:integration-test failsafe:verify`. The installed Java 21/Maven 3.9.11 runner is offline with synthetic settings/environment; full argv is in `phases/06-final-recovery-green/command.json`. All 604 main and 476 test Java sources compiled; unchanged production compiled in phase 05 and final test source in phase 06. Final `RecoveryProfileDeletionIT` covers 45 cases, including 21 drift controls for each of four profiles, rank/latest, query failure, restricted roles and non-contiguous/read-only positives. Existing restore/data/privilege/CLI/quarantine regressions pass.

Seven preserved container IDs and all 12 cached image IDs remain unchanged; disposable fixtures cleaned themselves up. Requested backend PID 11272 remains HTTP 200/UP at loopback port 52184. No original source, native authority, running-JAR directory, provider configuration or remote resource was changed.

## Rollback and next step

Remove only the new V41 recovery constants/history guard, paired test additions and this note; retain immutable migrations and historical recovery contracts. Parent owns tested-blob transfer, work-unit commit and fresh native assessment/consent. C3 full verification/browser labs and deployed/provider checks remain pending; this result is not production-readiness approval.
