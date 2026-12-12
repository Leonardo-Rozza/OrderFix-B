# OrdenFix v1 roadmap and handoff

Starting point for any new session. Updated 2026-12-12. The frontend lives in the sibling folder `mvgr-reparaciones-frontend` (GitHub `OrderFix`).

## Done and published

| Block | State | Detail |
| --- | --- | --- |
| Legal module replacement | Published 2026-12-12; V47 applied in production | `odd/tasks/legal-module-replacement.md` |
| Instant navigation | Published 2026-12-12 | frontend `odd/tasks/instant-navigation.md` |
| Frontend CI green | Published 2026-12-12; run 48988312323 green end to end, Playwright 168/168 | frontend `odd/tasks/ci-green.md` |

Frontend CI green fixed two production bugs: login notices lost after access deactivation or workshop closure (regression from lazy routes), and a stale Cobros date range after Back. Rule from now on: run the full Playwright suite locally with frontend `scripts/e2e-docker.sh` (needs Docker Desktop) before asking the owner to push; never use CI as the test machine. Local-only noise, not CI: ESLint also scans the ignored `release-validation.local/`, and one release test fails on macOS because `/var` is a symlink (use a non-symlinked `TMPDIR`). The published site has not been walked through by hand yet.

## Next, in order

1. **Backend recovery check.** `CI heavy (recovery)` failed on `ce01b85` only because GitHub could not download Maven; no test ran. Rerun it.
2. **Session and Google login.** The session stays open too long. Agreed direction: short access token, refresh token in an httpOnly cookie, logout on inactivity; then Google login. Facebook is out.
3. **Excel exports.** Workshop header, autofilters, frozen panes, currency format, totals.
4. **Module by module.** Repairs, customers, payments, inventory, dashboard.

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
