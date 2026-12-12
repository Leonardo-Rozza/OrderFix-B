# OrdenFix v1 roadmap and handoff

Starting point for any new session. Updated 2026-12-12. The frontend lives in the sibling folder `mvgr-reparaciones-frontend` (GitHub `OrderFix`).

## Done and published

| Block | State | Detail |
| --- | --- | --- |
| Legal module replacement | Published 2026-12-12; V47 applied in production | `odd/tasks/legal-module-replacement.md` |
| Instant navigation | Published 2026-12-12 | frontend `odd/tasks/instant-navigation.md` |

Both `main` branches match GitHub: backend `ce01b85`, frontend `b932924`. The published site has not been walked through by hand yet.

## Next, in order

1. **Frontend CI.** Fix committed 2026-12-12 on frontend branch `ci/node-24` (`314066d`), not pushed yet. Cause, reproduced on Node 22.12: jsdom objects come from another realm; Node 22 rejects jsdom's `ArrayBuffer` in `crypto.subtle.digest` (13 failures) and hangs serializing jsdom `FormData` for the QR upload (3 failures). CI now runs Node 24, the active LTS used locally: 1317 Vitest tests and 45 release tests pass. Node 22 stays listed in `engines` but is no longer tested. Local-only noise, not CI: ESLint also scans the ignored `release-validation.local/` (83 errors), and one release test fails on macOS because `/var` is a symlink (passes with a non-symlinked `TMPDIR`). Merged and pushed by the owner; run 48982271471 on `main`: lint, build and unit tests green, Playwright reached for the first time since August with 160 passed, 4 failed, 4 flaky. Failed (chromium): three in `e2e/account-access-exit.spec.ts` (lines 72 at 1280px and 320px, 128) expect an `authorization` header that arrives `undefined`; `e2e/account.spec.ts:73` never shows "No hay registros legales para tu usuario.", likely stale after the legal module replacement. Flaky: `e2e/mobile.spec.ts:787` (registration touch controls) finds 0 controls on mobile-320, mobile-390, mobile-landscape and mobile-webkit before a retry passes. Fixed on frontend branch `test/e2e-legal-mocks` (`252a201`), not pushed: the account mocks predate the legal module (the public `/api/legales/documentos` catalog has no token by design; the empty history reads "Todavía no aceptaste documentos."), and the register check now waits for the lazily loaded form before measuring. Verified only by lint and `playwright test --list`; the owner pushed it and CI still failed 3 tests. Lesson: stop using CI as the test machine. Since 2026-12-12 Playwright runs locally in Docker with frontend `scripts/e2e-docker.sh` (official image, git-visible tree, no host browsers); details and both root causes in frontend `odd/tasks/ci-green.md`. Two real production bugs found and fixed on frontend branch `fix/ci-green` (not pushed): logging out lost the login notices (access deactivation, workshop closure) because the guard redirect wins while lazy `/login` loads (regression from `b7f8d2e`), and Back in Cobros could show a stale date range. Local: 1319 unit tests, full Playwright suite 168/168, then 167 + 1 flaky (WebKit stall in the container, known, not reproduced alone).
2. **Backend recovery check.** `CI heavy (recovery)` failed on `ce01b85` only because GitHub could not download Maven; no test ran. Rerun it.
3. **Session and Google login.** The session stays open too long. Agreed direction: short access token, refresh token in an httpOnly cookie, logout on inactivity; then Google login. Facebook is out.
4. **Excel exports.** Workshop header, autofilters, frozen panes, currency format, totals.
5. **Module by module.** Repairs, customers, payments, inventory, dashboard.

## Waiting on the owner

- Railway database backup, if not taken yet.
- Legal texts v1 (`docs/legal/v1/`): name or company name, CUIT, address, contact email and jurisdiction; a lawyer's review; how long to keep the IP of each acceptance.
- Photo retention (5 years today) and automatic deletion after closure, off by default while the privacy draft promises 30 days.
- Private photos need their variables configured in Railway.

## Working agreements

- The owner pushes; never push on their behalf.
- Conventional commits without AI attribution.
- Do not install Playwright browsers locally; verify in the app's built-in browser.
- Never read `.env` files or send real emails without explicit approval.

## Ideas for later

Workshop contact and budget approval on the tracking page, a WhatsApp button per status change, WhatsApp automation as a PRO feature, ARCA invoicing, KPIs.
