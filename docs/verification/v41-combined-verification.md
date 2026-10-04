# Combined V41 verification — local evidence

The complete backend candidate `364a90a23e86b09b3b4fdb850651b5b5f3076fcb` passed canonical offline verification and all four independent real-browser laboratories. This is local functional evidence, not deployment or provider readiness.

## Verified scope

- Fresh public-only snapshot: 1,289 backend files, including every canonical source, test, script, POM, Dockerfile and public configuration; only eight task documents excluded.
- Compilation: 604 main and 476 test Java files. Snapshot source hashes remained unchanged across every phase; no behavior or test edits were made.
- Frontend: 513 current public files copied exactly; all 512 prior runtime public files remain identical. Dependencies were copied into isolation, with no escaping symlinks.
- Installed Java 21/Maven 3.9.11 offline, synthetic environment/settings, distinct npm user/global configs, cached PostgreSQL 16/16-alpine/Ryuk and installed browsers only. No downloads or real provider credentials/effects.

## Observed results

| Check | Fresh cases / classes | Result |
| --- | --- | --- |
| Focused export/closure/deletion/profile clusters | 980 / 64: 441 unit + 539 integration | Passed; exit 0 |
| Canonical `clean verify` | 10,605 / 427: 8,390 unit / 288 classes + 2,215 integration / 139 classes | Passed; exit 0; 56m38s |
| LegalRegistrationBrowserE2E | 1 Maven wrapper; 14 actual Playwright cases | Passed |
| PrivatePhotoBrowserE2E | 1 Maven wrapper; 4 actual Playwright cases | Passed |
| ExportBrowserE2E | 1 Maven wrapper; 2 actual Playwright cases | Passed |
| WorkshopClosureBrowserE2E | 1 Maven wrapper; 2 actual Playwright cases | Passed |

Every run had zero failures, errors and skips. The canonical verify-phase secret-property check ran successfully on all three packaged JARs. Focused/repeated reports are not added to canonical totals; the four Maven wrappers are distinct from 22 real Playwright cases.

## Real flows reached

- Desktop/mobile registration, recovery after lost responses, employee/workshop isolation, repairs and collections reached the UI. Verification tokens and password-reset HTML were observed through local RecordingEmailSender mailboxes (12 verification-token files and two reset-email files), NOT delivered to an SMTP inbox.
- Four desktop/mobile photo flows verified consent, synthetic lost-acknowledgement recovery, reads, deletion and foreign/anonymous access rejection; local storage only, not Cloudinary.
- Desktop/mobile exports downloaded actual ZIP and XLSX files. Hashes, complete ZIP manifests, valid spreadsheet archives, own-customer inclusion and foreign-customer exclusion were verified.
- Desktop/mobile closure/recovery verified restricted ZIP download, rejected old sessions, blocked operational routes and state restored from the server. Four open/restricted UI screenshots are retained.

## Reproducible proof and preservation

Proof root: `/private/tmp/ordenfix-v41-c3.o5sjef1f`. Each phase retains exact command/environment/cwd/timestamps/exit, fresh XML and log hashes, per-class counts, and before/after source manifests. Browser logs, reports, local mailboxes, downloads and screenshots are preserved under `browser-evidence/`; their original scoped OS-temp outputs remain intact.

Canonical proof: `phases/02-clean-verify/fresh-test-counts.json` and `artifact-manifest.json`; log SHA256 `553339bdfde6b560953f0a8d65df1dec0b51bfd6b421e625a0417daff1c55a1b`.

Seven existing containers and all twelve remaining cached image IDs were preserved; no owned test fixture containers or browser listeners remain. The requested existing backend stayed HTTP200/UP at `127.0.0.1:52184`; its PID11272 and running JAR were unchanged. Six unrelated dirty files were preserved. No original source, Git, tracker, native-review authority, remote or deployment writes were performed by this verifier.

Prior failed proofs remain untouched. One initial snapshot guard rejected the tracked public `.env.example`; the corrected setup preserved this attempt and no test had run during it. Java/JUnit browser outputs were located in newly created scoped OS-temp directories despite the reported temporary-directory property, then copied/hash-verified without changing canonical tests.

## Remaining limits

- Offline Dockerfile image build remains unverified because of the previously recorded MapStruct processor cache gap; it was not retried or downloaded around.
- Railway/Vercel deployment, real SMTP/inbox delivery, Cloudinary and Mercado Pago checks were not run.
- Durable repair-ready email delivery worker/API, its UI (E2/E3), paid-PRO lifecycle/features and the separate DateInput intermittency remain outside this correction's verified scope.
- Parent owns the verification-note work-unit commit and native assessment; this local test result grants no new native review consent or production approval.
