# Security hardening (batch 1)

## Objective
Close the verified security gaps from the 2026-12-08 architecture/security review without touching the `legal/` module or adding migrations.

## Problem
- Rate-limit client IP: `PublicEndpointRateLimitFilter.clientAddress` takes the FIRST `X-Forwarded-For` value when `TRUST_FORWARDED_HEADERS=true` (client-controlled, spoofable); with it off, every client behind Railway's proxy shares the proxy IP bucket.
- MercadoPago webhook validator returns `true` (accepts unsigned events) when the secret is blank and the integration is disabled (`MercadoPagoWebhookSignatureValidator.java:31`).
- No explicit security response headers in Spring Security; CORS sends `Allow-Credentials: true` although auth is a bearer header and the backend sets no cookies.
- Login is throttled only per IP (in-memory); no per-account backoff against distributed credential stuffing.
- Excel export writes user text cells without quote-prefix (POI string cells are not formulas, so LOW: defense in depth for when a user edits the cell).
- Frontend (`mvgr-reparaciones-frontend/vercel.json`) sends no security headers (CSP, frame, nosniff, referrer).

## Scope / constraints
- Backend repo `mvrg-backend`, frontend repo `mvgr-reparaciones-frontend`. Work-unit commits directly on `main` in each repo (user's standing workflow; user pushes). No PRs.
- Do not modify `legal/**`, Flyway migrations, or anything on the heavy CI paths.
- No new dependencies. Java 21 offline Maven.
- Out of scope (later batch): moving the session off localStorage (httpOnly refresh cookie), DB-backed lockout, scheduler locks.

## TDD
ON — retained explicit session approval (see `odd/tasks/employee-email-status.md:15`). Observed RED before production edits, then GREEN, then refactor.
- Backend runner: `JAVA_HOME=/Users/leonardorozza/Library/Java/JavaVirtualMachines/corretto-21.0.10/Contents/Home ./mvnw -o -B test -Dtest='<Pattern>*Test*' -Dsurefire.failIfNoSpecifiedTests=false`
- Frontend runner: `npx vitest run <file>` and `npm run build`.

## Delivery
Forecast ~700 authored lines across both repos, one commit per task. Strategy: work-unit commits on `main`, no PR slicing (user pushes main directly).

## Tasks
- [x] T1 Rate-limit client IP via trusted-proxy CIDRs: walk `X-Forwarded-For` right-to-left skipping trusted hops; only when the socket peer is trusted. New `TRUSTED_PROXY_CIDRS` (empty default = socket peer only). `TRUST_FORWARDED_HEADERS` no longer trusts the first hop. Update `application.properties` + `DEPLOY.md`.
- [x] T2 Webhook validator: blank secret always rejects.
- [x] T3 Spring security headers (HSTS, frame deny, nosniff, referrer policy) + CORS `allowCredentials(false)`.
- [x] T4 Per-account login backoff (in-memory, keyed by normalized email, same generic response; counts unknown emails too to avoid enumeration).
- [x] T5 Excel export: quote-prefix text cells starting with `= + - @ \t \r`.
- [x] T6 Frontend `vercel.json` security headers including an enforced CSP compatible with the Vite build, Google Fonts and Sentry.

## Acceptance
Each task has a focused test observed RED then GREEN; fast tier (`-Pit-fast`) relevant suites green; frontend build + vitest green.

## Progress / evidence
Backend T1-T5 and frontend T6 done on `main` in each repo (unpushed).

- T1 `2be1c7b` fix(security): resolve rate-limit client IP via trusted proxy CIDRs. New `TrustedProxyClientAddressResolver` + `security.rate-limit.trusted-proxy-cidrs` (`TRUSTED_PROXY_CIDRS`); invalid CIDR fails at startup (`RateLimitProperties.validate`); `TRUST_FORWARDED_HEADERS` is deprecated, no effect, WARN at startup if true. RED: `TrustedProxyClientAddressResolverTest` 8/8 failed against a stub with the legacy leftmost-XFF behavior. GREEN: resolver 8/8, `PublicEndpointRateLimitFilterTests` 15/15, rate-limit properties tests, `LegalAcceptanceHttpSettingsTest` 116/116. Adjusted `PublicEndpointRateLimitFilterTests` (trusted case now uses CIDR) and two `*RateLimitPropertiesTest` assertions. Skipped: no filter-level Spring-context startup test for invalid CIDR (covered at resolver level).
- T2 `6299328` fix(security): reject MercadoPago webhooks when no signing secret is set. RED: `MercadoPagoSignatureTests.sinSecretoSiempreSeRechazaAunConMpDeshabilitado` failed (old test asserted `true`, renamed/inverted). GREEN: MercadoPago* suites 197/197. Contract tests mock the validator; no flow relied on unsigned webhooks.
- T3 `d9e69f2` feat(security): explicit headers + CORS `allowCredentials(false)`. RED: new `SecurityHeadersTest` 2/3 failed (Referrer-Policy missing, `Access-Control-Allow-Credentials: true`). GREEN: 3/3 plus `Legal*SecurityTest` 25/25. `server.forward-headers-strategy` is NOT set and was not added: behind Railway's TLS-terminating proxy Spring sees plain HTTP, so HSTS is likely NOT emitted (Spring only writes it for secure requests). Recommendation: set `server.forward-headers-strategy=framework` (or `FORWARDED_HEADERS`) only after verifying it against Railway, or emit HSTS at the edge/Vercel.
- T4 `15b5dda` feat(security): per-account login backoff. `LoginAttemptLimiter` (bounded LRU, synchronized, injectable Clock, `security.login-backoff.*` defaults 5 failures / 15m window / 15m lockout / 10000 entries), `TooManyLoginAttemptsException` -> generic 429 + Retry-After. RED: `LoginAttemptLimiterTest` 4/8 failed against a no-op stub. GREEN: 8/8, `AuthServiceTest` 12/12, `AuthTests` 8/8. Known tradeoff: an attacker can lock a victim's email for 15 minutes; per-instance state.
- T5 `2ed077b` fix(security): quote-prefix formula-like Excel text cells. Prefixed style cached per (format, band) in `Estilos`, applied in `terminarHoja` (which overwrites per-cell styles). RED: new `ExportServiceTest` case failed (`[=Cliente de prueba] expected: true`). GREEN: `*Export*Test*` suites all pass incl. `ExportTests` flow.
- T6 frontend `ebf200d` feat(security): add Vercel security response headers. Enforced CSP (`script-src 'self'`, Google Fonts hosts, `connect-src 'self' https:` until the prod API origin is pinned), X-Frame-Options DENY, nosniff, Referrer-Policy, Permissions-Policy; no HSTS (Vercel serves it). RED: `src/config/securityHeaders.test.ts` 2/3 failed. GREEN: 3/3 (parent re-ran it), `npm run build` ok, full vitest 1242 passed. Unverified until deployed: CSP violations in the browser console, `curl -I` on the deployed URL.
- Combined run: `-Dtest='*RateLimit*Test*,*Webhook*Test*,*Auth*Test*,*Export*Test*,*Security*Test*,*Cors*Test*,TrustedProxy*Test*,LoginAttempt*Test*,MercadoPago*Test*,SecurityHeadersTest'` -> 504 tests, 0 failures, BUILD SUCCESS. Full `verify` / `-Pit-fast` not run.

## Engram mirror
Pending: Engram tools unavailable in this session.
