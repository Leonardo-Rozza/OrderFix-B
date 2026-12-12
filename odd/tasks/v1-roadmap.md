# OrdenFix v1 roadmap and handoff

Starting point for any new session. Updated 2026-12-12. The frontend lives in the sibling folder `mvgr-reparaciones-frontend` (GitHub `OrderFix`).

## Done and published

| Block | State | Detail |
| --- | --- | --- |
| Legal module replacement | Published 2026-12-12; V47 applied in production | `odd/tasks/legal-module-replacement.md` |
| Instant navigation | Published 2026-12-12 | frontend `odd/tasks/instant-navigation.md` |

Both `main` branches match GitHub: backend `ce01b85`, frontend `b932924`. The published site has not been walked through by hand yet.

## Next, in order

1. **Frontend CI.** Red on every recorded `main` run since August, so the Playwright step never runs. 16 failures: 13 in `src/api/repairPhotos.test.ts`, 3 in `src/components/DatosCobroFormModal.test.tsx`. CI uses Node 22.12 (`.github/workflows/ci.yml`); locally Node 24 passes. The 13 come from `crypto.subtle.digest` rejecting the simulated file's `ArrayBuffer` (`src/api/repairPhotos.ts:64`), a test-environment mismatch. The other 3 probably share the cause; not confirmed. Expect more findings once Playwright runs.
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
