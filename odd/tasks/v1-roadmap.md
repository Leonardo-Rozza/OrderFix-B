# OrdenFix v1 roadmap and handoff

Starting point for any new session. Updated 2026-12-12. The frontend lives in the sibling folder `mvgr-reparaciones-frontend` (GitHub `OrderFix`).

## Done and published

| Block | State | Detail |
| --- | --- | --- |
| Legal module replacement | Published 2026-12-12; V47 applied in production | `odd/tasks/legal-module-replacement.md` |
| Instant navigation | Published 2026-12-12 | frontend `odd/tasks/instant-navigation.md` |
| Frontend CI green | Published 2026-12-12; run 48988312323 green end to end, Playwright 168/168 | frontend `odd/tasks/ci-green.md` |
| Backend recovery check | 2026-12-12: fresh `CI heavy (recovery)` run 48989873222 at `70af3a0` green, 39 recovery ITs (V47 included) | Reruns of run 48975380200 failed twice before any test because `mvnw` could not download Maven 3.9.11 (`wget` rejected in about 165 ms; `mvnw` hides the reason). If it recurs, set `MVNW_VERBOSE` and retry the download in `ci-heavy.yml` |

Frontend CI green fixed two production bugs: login notices lost after access deactivation or workshop closure (regression from lazy routes), and a stale Cobros date range after Back. Rule from now on: run the full Playwright suite locally with frontend `scripts/e2e-docker.sh` (needs Docker Desktop) before asking the owner to push; never use CI as the test machine. Local-only noise, not CI: ESLint also scans the ignored `release-validation.local/`, and one release test fails on macOS because `/var` is a symlink (use a non-symlinked `TMPDIR`). The published site has not been walked through by hand yet.

## Next, in order

1. **Session and Google login.** The session stays open too long. Sliding session built on `feat/sliding-session` in both repos and verified locally (`odd/tasks/sliding-session.md`): a 30-minute token renewed while active, closed when idle, capped at 12 hours. It waits for the owner to push, deploy both together and test. The httpOnly cookie was deferred, because the API on `*.up.railway.app` is cross-site with `orden-fix.com.ar` and Safari blocks third-party cookies; it needs `api.orden-fix.com.ar` first. Then Google login, on its own branch; it needs the owner to create the OAuth client. Facebook is out.
2. **Excel exports.** Workshop header, autofilters, frozen panes, currency format, totals.
3. **Module by module.** Repairs, customers, payments, inventory, dashboard.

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

Pricing and margin advisor (owner idea, 2026-12-12; after the module review): parts are bought in dollars and repairs are sold in pesos. From the repair and parts data, report the real margin per repair after deflating by monthly inflation and the exchange rate, show whether the workshop is earning or losing money, and suggest how much to raise each repair. Later, let the owner set a target margin so suggested prices follow monthly inflation. Needs an inflation and exchange-rate source.

Workshop contact and budget approval on the tracking page, a WhatsApp button per status change, WhatsApp automation as a PRO feature, ARCA invoicing, KPIs.
