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
- Backend runner: `JAVA_HOME pointing to a Java 21 JDK ./mvnw -o -B test -Dtest='<Pattern>*Test*' -Dsurefire.failIfNoSpecifiedTests=false`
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
- [x] T7 Login backoff hardening: key by (normalized email + resolved client IP); atomic reserve-before-authenticate; eviction prefers non-locked entries; single source of defaults, drop AuthService convenience constructor.
- [x] T8 `TrustedProxyClientAddressResolver`: malformed XFF token stops the walk at the last valid untrusted hop (or peer); canonicalize every returned address.
- [x] T9 Email diagnostics: reason code (SENDER/RECIPIENT/SUBJECT/BODY) in `ResendEmailClient.prepare` + sender log; fail fast at startup when `mail.enabled=true` and `mail.from` is not a single valid mailbox; docs (`docs/operations/email.md`, DEPLOY.md MAIL_FROM).
- [x] T10 Hikari `max-lifetime` / `keepalive-time` for Railway Postgres idle closes; DEPLOY.md variables.
- [x] T11 Review cleanups: `CorsConfig` indentation + comment; doc JAVA_HOME path; progress notes (cron removal, HSTS).
- [x] T12 Login backoff counts only credential failures: `BadCredentialsException`, `UsernameNotFoundException` and `AccountStatusException` (account-state probing) stay counted; any other exception (infrastructure, e.g. `InternalAuthenticationServiceException`, DB outage) releases the reservation atomically and is rethrown.
- [x] T13 `TrustedProxyClientAddressResolver.parseLiteral`: strict IPv4/IPv6 literal parsing, no DNS on attacker input.
- [x] T14 Cleanups: login-backoff property comment (key = email + client IP, `TRUSTED_PROXY_CIDRS` behind a proxy); `ResendEmailClient` null message reason `MESSAGE`; test-local `ClosureReason` removed; `MailFromValidator` startup test.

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

## Follow-up (T7-T11, same day, backend, unpushed)
- T7 `9701807` fix(security): scope login backoff by email and client IP, reserve attempts atomically. Key = normalized email + address from `TrustedProxyClientAddressResolver` (AuthController builds it from `RateLimitProperties`, same as the filter). `reserveAttempt` counts under the lock before `authenticate`; success clears; no `recordFailure`. Eviction prefers the oldest non-locked entry (runs before inserting, so the new key is never the victim), oldest locked only when all are locked. Defaults are constants shared by the `@Value` placeholders; no-arg constructor and `AuthService` convenience constructor removed. RED: 6/12 `LoginAttemptLimiterTest` failed against a stub with legacy semantics (incl. 20-thread race, IP scoping, locked-entry flooding, all-locked eviction). GREEN: 12/12, `AuthServiceTest` 12/12, `AuthTests` 8/8, `LegalRegistrationControllerTest` 6/6 (constructor/login signature adjusted in it and `LegalRegistrationHttpITSupport`, compile only).
- T8 `d87a498` fix(security): stop proxy chain walk at malformed hop and canonicalize client address. RED: 4 failures in `TrustedProxyClientAddressResolverTest` (malformed left token returned the peer; IPv6 spellings not canonical). GREEN: 11/11 plus `PublicEndpointRateLimitFilterTests` 15/15. Behavior change: `1.1.1.1,,2.2.2.2` now resolves to `2.2.2.2` (was peer); IPv6 now always prints the uncompressed `getHostAddress()` form, IPv4-mapped collapses to IPv4.
- T9 `2c82e05` feat(email): report which message part is invalid and fail fast on invalid MAIL_FROM. Incident cause: `MAIL_FROM` set with literal double quotes, rejected by `InternetAddress.parse(strict)`. `ResendEmailClient.InvalidMessageException` carries `Reason` (SENDER/RECIPIENT/SUBJECT/BODY), still an `IllegalArgumentException`; sender logs `(remitente inválido)` etc., never values. New `MailFromValidator` component fails startup when `mail.enabled=true` and `mail.from` is not one valid mailbox (message hints "sin comillas", does not print the value). RED: 7 sender, 7 client and 9 validator tests failed against stubs. GREEN: client 58, sender 22, validator 12, all `*Email*`/`Resend*` suites 476 tests. Docs: `docs/operations/email.md` (config row + diagnostic table), DEPLOY.md MAIL_FROM row. A single-quoted sender is a syntactically valid mailbox and is accepted. Existing mail-enabled ITs use the main-default (valid) sender or runner contexts that do not scan the validator.
- T10 `49363d0` fix(db): `spring.datasource.hikari.max-lifetime=${DB_MAX_LIFETIME_MS:300000}` and `keepalive-time=${DB_KEEPALIVE_TIME_MS:60000}` plus DEPLOY.md rows. Config-only, no committed test. `src/test/resources/application.properties` shadows the main file and sets no Hikari values (no conflict, but tests do not exercise the new lines); a throwaway `ApplicationContextRunner` check (not committed) confirmed the property names bind to `HikariDataSource` (300000 / 60000). The legal module builds its own Hikari pools in code; they are not affected by these properties.
- T11 `5716fa4` style(security): `CorsConfig` indentation + comment on origin patterns; this document's JAVA_HOME made generic.
- Not part of this hardening: the nightly cron removal (`e5c542a`) was a separate, user-requested CI change.
- HSTS: likely not emitted behind Railway's TLS-terminating proxy (Spring sees plain HTTP and `forward-headers-strategy` is unset); no change made. The frontend on Vercel serves HSTS.
- Follow-up combined run: `-Dtest='*RateLimit*Test*,*Auth*Test*,*Login*Test*,*TrustedProxy*Test*,*Email*Test*,*Resend*Test*,*Security*Test*,*Cors*Test*,MailFromValidatorTest,LegalRegistrationControllerTest'` -> 687 tests, 0 failures, BUILD SUCCESS. Full `verify` / `-Pit-fast` not run.

## Final review fixes (T12-T14, same day, backend, unpushed)
- T12 `2ae43d7` fix(security): `LoginAttemptLimiter.reserveAttempt` now returns a `Reservation`; `release` undoes it atomically under the lock (decrement; if that reservation triggered the lockout it unlocks back to maxFailures-1; ignored if the window rolled over). `AuthService` keeps counted: `BadCredentialsException` (incl. AccountSessionPolicy `rejected()`), `UsernameNotFoundException`, `AccountStatusException` (disabled/locked/expired: credential-probing signals, keeps behavior uniform); any other exception/Error (e.g. `InternalAuthenticationServiceException`, DB failure while issuing the session) releases and rethrows. RED: 2 `AuthServiceTest` failures (infra failure counted -> 429) + 2 `LoginAttemptLimiterTest` errors against a no-op `release`. GREEN: AuthServiceTest 15/15, LoginAttemptLimiterTest 15/15 (incl. mixed release/failure concurrency), AuthTests 8/8.
- T13 `993c6f3` fix(security): `parseLiteral` is a hand-written strict parser and never calls `InetAddress.getByName` (previously `999.1.1.1` passed the regex and reached `getByName`, which can fall back to DNS). IPv4 = 4 decimal octets 0-255, leading zeros rejected (octal/decimal ambiguity); IPv6 = hex groups 1-4, one `::`, optional dotted IPv4 tail, zone ids rejected; IPv4-mapped returns 4 bytes. RED: 2 of the new parameterized cases failed (leading-zero octets) against the old parser; other invalid inputs were already rejected incidentally. GREEN: resolver 39/39, rate-limit suites pass.
- T14 `54f2fb6`: login-backoff property comment (key email + IP, TRUSTED_PROXY_CIDRS required behind a proxy); `Reason.MESSAGE` for a null message (log `(mensaje ausente)`, docs table updated); test-local `ClosureReason` removed (uses `ResendEmailClient.Reason`); `MailFromValidatorTest` gained `ApplicationContextRunner` cases (valid starts with bean present, quoted sender fails, disabled+blank starts). RED: `aMissingMessageIsReportedAsMessageNotBody` failed. GREEN: client 59, sender 23, validator 15.
- Final run `-Dtest='*Auth*Test*,*Login*Test*,*TrustedProxy*Test*,*RateLimit*Test*,*Resend*Test*,*Email*Test*,MailFromValidator*Test*,LegalRegistrationControllerTest'` -> 689 tests, 0 failures, BUILD SUCCESS. Full `verify` / `-Pit-fast` not run.

## Engram mirror
Pending: Engram tools unavailable in this session.
