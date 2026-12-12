# Sliding session

## Objective

Close idle sessions. A session stays alive while the user works and ends after a period of inactivity, with a hard cap on total length.

## Problem

There is one stateless access JWT, valid for `JWT_EXPIRATION`. Nothing renews it, nothing ends it on inactivity, and there is no server-side logout. Lowering `JWT_EXPIRATION` alone would log users out mid-work, and logout purges pending charges.

## Decision

A sliding access token, still kept in the frontend store (localStorage).

- The access token is short: the idle timeout (default 30 minutes).
- While the user is active, the frontend renews it with `POST /api/auth/refresh`, which needs the current valid token.
- When the user is idle, nothing renews it. It expires and the next screen asks for login with an inactivity notice.
- An absolute cap (default 12 hours from login) stops renewal. A stolen token cannot be stretched forever.
- `token_version` revocation keeps working unchanged.

Rejected for now: an httpOnly refresh cookie. Frontend (`www.orden-fix.com.ar`) and API (`*.up.railway.app`) are cross-site, so the cookie would be third-party, and Safari blocks those. It needs `api.orden-fix.com.ar` or a Vercel proxy first. It can be added later on top of this design. What it would add: protection of the token against XSS.

Known effect of the deploy: tokens issued before it lack the new claims and fail verification, so every user logs in once.

## Contract

- New claims: `sid` (random id created at login, kept across renewals) and `auth_time` (login time, epoch seconds, kept across renewals).
- Access `exp` = `min(now + idleTimeout, auth_time + maxLifetime)`.
- `POST /api/auth/refresh`: requires a valid Bearer token. It returns the same body as login (`token`, `type`, `email`, `emailVerificado`). It refuses (401) once `auth_time + maxLifetime` has passed.
- Properties: `security.session.idle-timeout` (default `PT30M`), `security.session.max-lifetime` (default `PT12H`). They replace `security.jwt.expiration`.
- The frontend identifies a session by `sid`, not by the token string, because the token string now rotates.

## Scope

- Backend: claims, properties, refresh endpoint, security chain, tests.
- Frontend: renew action, activity tracking, renewal on activity, idle logout with notice, cross-tab sync, session identity by `sid`, unit and e2e tests.
- Out of scope: Google login (next feature, needs the owner's OAuth client), httpOnly cookie, server-side logout.

## Branches

- Backend `feat/sliding-session`.
- Frontend `feat/sliding-session`.

## Tasks

- [x] T1 Backend: `sid` and `auth_time` claims, session properties, `POST /api/auth/refresh`, tests. Route: delegated writer (2+ non-trivial files).
- [x] T2 Frontend: renewal on activity, idle logout with notice, cross-tab sync, `sid` identity, tests. Route: delegated writer (2+ non-trivial files).
- [x] T3 Verify: backend `clean verify -Pit-fast`, frontend `tsc -b`, lint, unit, build, full Playwright via `scripts/e2e-docker.sh`. The manual idle run moved to the owner's post-deploy test (see Verification evidence).
- [x] T4 Update `v1-roadmap.md`.

## Checks

- TDD: not configured for this project. Ordinary functional checks.
- Backend: `JAVA_HOME` set to Corretto 21, then `./mvnw --batch-mode --no-transfer-progress clean verify -Pit-fast`.
- Frontend: `npx tsc -b`, `npx eslint . --ignore-pattern 'release-validation.local/**'`, `npx vitest run`, `npm run build`, `scripts/e2e-docker.sh`.

## Progress

Built and verified locally on 2026-12-12. Not pushed or deployed yet.

### Commits

- Backend `c36ea13` feat(auth): renew sessions while active and expire them when idle.
- Backend `d0c112e` fix(auth): renew sessions inside the clock-skew leeway (review follow-up).
- Frontend `4d9d179` feat(auth): keep the session alive while active and close it when idle.
- Frontend `399d7c4` fix(auth): judge token expiry by server time across reloads.
- Frontend `80e42bf` fix(auth): harden session renewal against races (review follow-up).

### What the frontend does

- `SessionKeeper` is mounted in the root route. User input (pointer, keys, touch, wheel, tab visible) renews the token once it is older than 60 s, single-flight.
- Two minutes before `exp` it shows "Tu sesión está por cerrarse por inactividad." with "Seguir conectado".
- At `exp` it hands off a notice, logs out and goes to `/login`. The notice says idle, or "venció" when the last renewal could not move `exp` (12 h cap).
- Expiry uses server time: an offset from `iat` at receipt, persisted in `ordenfix-clock-offset`.
- Tabs sync through `storage` events. For the same `sid`, only a later `exp` is adopted.
- A 401/403 for a request sent with an older token of the same `sid` retries once with the current token instead of closing the session.
- Session identity is the `sid` claim, not the token string.

### Verification evidence

- Backend `clean verify -Pit-fast` at `d0c112e`: unit 1900/0 failures, integration 689/0 failures (10 skipped).
- Frontend at `80e42bf`: `tsc -b` OK, lint OK, unit 1380/1380, build OK, release 45/45, Playwright 170 passed + 1 flaky (the known WebKit `navigation-mobile.spec.ts:84`, passed on retry). New `e2e/session-idle.spec.ts` passed.
- Native review: backend `c36ea13` high risk, granted, approved and acknowledged; advisory findings fixed in `d0c112e` (medium, under budget). Frontend `4d9d179`+`399d7c4` high risk, granted, approved and acknowledged; its warnings fixed in `80e42bf`.
- Not run: the `e2e-real` suite against a real backend (needs local Playwright browsers, which we do not install) and a manual idle run (a local backend would send real verification emails). Covered instead by backend HTTP tests and mocked Playwright with `page.clock`.

### Rollout

Deploy backend and frontend together. Every user logs in once. In-flight export or closure reauthentications must be repeated. `JWT_EXPIRATION` can be removed from Railway. Details in `DEPLOY.md`.

### Next

Owner pushes both branches and tests: leave the app idle 30 minutes, work across the 28-minute mark, open two tabs. Then Google login on its own branch.
