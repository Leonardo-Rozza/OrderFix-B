# OrdenFix v1 roadmap and handoff

Starting point for any new session. Updated 2026-12-15. The frontend lives in the sibling folder `mvgr-reparaciones-frontend` (GitHub `OrderFix`).

## Done and published

| Block | State | Detail |
| --- | --- | --- |
| Legal module replacement | Published 2026-12-12; V47 applied in production | `odd/tasks/legal-module-replacement.md` |
| Instant navigation | Published 2026-12-12 | frontend `odd/tasks/instant-navigation.md` |
| Frontend CI green | Published 2026-12-12; run 48988312323 green end to end, Playwright 168/168 | frontend `odd/tasks/ci-green.md` |
| Sliding session | Published 2026-12-13 | `odd/tasks/sliding-session.md` (30-minute token renewed while active, 12-hour cap) |
| Module review: Reparaciones | Published 2026-12-13/14 | `odd/tasks/review-reparaciones.md` |
| Module review: Presupuestos | Published 2026-12-14 | `odd/tasks/review-presupuestos.md` |
| Module review: Cobros | Published 2026-12-14 (backend 2ffeb38; V50 is fix-forward; production JVM in Argentina time) | `odd/tasks/review-cobros.md` |
| Module review: Inventario | Published 2026-12-15 (backend ec1581b, frontend c94022f; V51–V53 are fix-forward, never roll back past ec1581b) | `odd/tasks/review-inventario.md`; also fixed the production bug where deleting a repair part answered 204 but kept the part and inflated stock |
| Module review: Clientes and Equipos | Published 2026-12-15 (backend f6a3601, frontend cd35382; V54 adds an index only) | `odd/tasks/review-clientes-equipos.md` |
| Backend recovery check | 2026-12-12: fresh `CI heavy (recovery)` run 48989873222 at `70af3a0` green, 39 recovery ITs (V47 included) | Reruns of run 48975380200 failed twice before any test because `mvnw` could not download Maven 3.9.11 (`wget` rejected in about 165 ms; `mvnw` hides the reason). If it recurs, set `MVNW_VERBOSE` and retry the download in `ci-heavy.yml` |

Frontend CI green fixed two production bugs: login notices lost after access deactivation or workshop closure (regression from lazy routes), and a stale Cobros date range after Back. Rule from now on: run the full Playwright suite locally with frontend `scripts/e2e-docker.sh` (needs Docker Desktop) before asking the owner to push; never use CI as the test machine. Local-only noise, not CI: ESLint also scans the ignored `release-validation.local/`, and one release test fails on macOS because `/var` is a symlink (use a non-symlinked `TMPDIR`). The published site has not been walked through by hand yet.

## Next, in order

The owner paused here on 2026-12-15 ("eso lo dejamos para más adelante"). Use the same method for each
module:
1. Cut `review/<module>` in both repos.
2. Map the backend and the frontend.
3. Check the doubtful cases hands-on on the local stack.
4. Write the findings document, and ask the owner one decision at a time.
5. Fix with TDD.
6. Run the full verify and the e2e.
7. Run the Gentle AI review.
8. Merge and deploy after the owner's go-ahead: backend first when the frontend needs new endpoints.

1. **Dashboard (Inicio).** Check that the numbers are right, and add the missing KPIs, one of the
   biggest gaps against competitors.
2. **Planes y suscripción.**
   - The FREE monthly repair quota uses `YearMonth.now(Clock.systemUTC())`. It should use the Argentine
     month, like the production JVM.
   - Also unverified: that cobro times show the Argentine hour in production.
3. **Usuarios y empleados.** ADMIN and technician permissions, invitations, profile.
4. **Página de seguimiento del cliente.** The page the end customer sees, with budget approval. Idea:
   add the workshop's contact details.
5. **Excel exports.** Workshop header, autofilters, frozen panes, currency format, totals.
6. **Google login.** On its own branch. It needs the owner to create the OAuth client. Facebook is
   out. The httpOnly cookie waits for `api.orden-fix.com.ar`.

Small items carried over:
- From the Clientes review, two optional tests to add with the next backend code change:
  - Quick intake picking the oldest of two legacy customers with the same phone digits.
  - Other `InvalidDataAccessApiUsageException` cases still answering 500.
- `MoneyInput` only accepts whole pesos, so cents cannot be typed.

## Waiting on the owner

- Railway database backup, if not taken yet.
- Legal texts v1 (`docs/legal/v1/`): name or company name, CUIT, address, contact email and jurisdiction; a lawyer's review; how long to keep the IP of each acceptance.
- Photo retention (5 years today) and automatic deletion after closure, off by default while the privacy draft promises 30 days.
- Private photos need their variables configured in Railway.

## Working agreements

- Pushes are batched. Claude merges and pushes only after the owner's explicit go-ahead in the conversation, and only when every check passed.
- Conventional commits without AI attribution.
- Do not install Playwright browsers locally; verify in the app's built-in browser.
- Never read `.env` files or send real emails without explicit approval.

## Ideas for later

Pricing and margin advisor (owner idea, 2026-12-12; after the module review): parts are bought in dollars and repairs are sold in pesos. From the repair and parts data, report the real margin per repair after deflating by monthly inflation and the exchange rate, show whether the workshop is earning or losing money, and suggest how much to raise each repair. Later, let the owner set a target margin so suggested prices follow monthly inflation. Needs an inflation and exchange-rate source.

Workshop contact and budget approval on the tracking page, a WhatsApp button per status change, WhatsApp automation as a PRO feature, ARCA invoicing, KPIs.
