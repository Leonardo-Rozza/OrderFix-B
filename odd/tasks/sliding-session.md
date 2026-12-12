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

- [ ] T1 Backend: `sid` and `auth_time` claims, session properties, `POST /api/auth/refresh`, tests. Route: delegated writer (2+ non-trivial files).
- [ ] T2 Frontend: renewal on activity, idle logout with notice, cross-tab sync, `sid` identity, tests. Route: delegated writer (2+ non-trivial files).
- [ ] T3 Verify: backend `clean verify -Pit-fast`, frontend `tsc -b`, lint, unit, build, full Playwright via `scripts/e2e-docker.sh`, plus a manual idle run in the built-in browser with a short idle timeout.
- [ ] T4 Update `v1-roadmap.md`.

## Checks

- TDD: not configured for this project. Ordinary functional checks.
- Backend: `JAVA_HOME` set to Corretto 21, then `./mvnw --batch-mode --no-transfer-progress clean verify -Pit-fast`.
- Frontend: `npx tsc -b`, `npx eslint . --ignore-pattern 'release-validation.local/**'`, `npx vitest run`, `npm run build`, `scripts/e2e-docker.sh`.

## Progress

Exploration done. Next: T1.
