# Hard tests before launch

## Objective
Try to break the application on purpose, locally, and fix what breaks before the public launch.

## Scope
- Local only: own database copy `ordenfix_hard`, synthetic accounts, email and payments off.
- Out of scope: load or attacks against production, which need the owner's explicit approval.

## Tasks
- [x] H1 Isolation: another workshop, an employee and an anonymous visitor against every endpoint; forged and altered tokens.
- [x] H2 Malformed data: wrong types, extreme sizes and numbers, control characters, paging and sorting. Nothing may answer 500.
- [x] H3 Races: the same action many times at once (charges, stock, quotes, deliveries, registration).
- [x] H4 Many users at once: response times and errors under sustained load, and recovery afterwards.
- [x] H5 Fix the confirmed findings, each with a test that fails first.

## Route
Inline: scripts against a running application. Fixes are routed one by one.

## Checks
TDD on for fixes, runner `./mvnw test`. RDD off in this clone by the owner's choice.

## Findings
Fixed, each with a test unless noted:
1. The public rate limits could be skipped by percent-encoding the path (`/api/auth/%6Cogin`). They now compare the path as Spring MVC matches it.
2. Missing or blank parameters, a huge page, an odd sort expression, a null quote item and an extreme cash date answered 500. They answer 400.
3. A warranty of 2147483647 days was accepted and then blocked the delivery. The limit is 3650 days, also explained in the web form.
4. Two people changing or deleting the same record at once could get a 500. They get 409 `CAMBIO_SIMULTANEO`.
5. Forty anonymous 19 MB bodies exhausted the memory and left the application unresponsive. Bodies are limited to 16 KB on public routes and 128 KB elsewhere; photo content and the QR keep their own limits. The image also exits when memory runs out, so the platform restarts it (no automated test).
6. Checking a photo decoded its whole raster (75 to 200 MB), so a few at once made valid photos fail or exhausted the memory. The check keeps a sample, photos in transit share 64 MB, and the storage read reserves the exact size. Verdicts matched the previous check on 21,155 intact and damaged photos.
7. The Excel of one workshop with about 49,000 rows, downloaded while others worked, exhausted a 384 MB heap. It is written in stretches; 596,360 cells matched the previous file except for the generation time. Its format is covered by tests; its memory use was only measured.

No findings: isolation between workshops, roles, tokens, CORS, the unsigned webhook, stock, charges, quotes, deliveries, order numbers and duplicate registration under 24 simultaneous requests.

## Measurements
Local machine, one workshop with 8,000 repairs and 8,000 charges, users that ask again as soon as they are answered:
- 512 MB heap: 20 users p95 146 ms; 100 users p95 450 ms; 200 users p95 742 ms; no 5xx.
- 384 MB heap (what the image takes of a 512 MB instance): 60 heavy photo uploads and 60 downloads at once without errors, and the largest Excel in 2.5 s with 60 users working.

These numbers do not describe production, whose machine and database are different.

## Known and left as is
- A workshop over 50,000 rows gets "Esperá un momento" for the whole Excel, although waiting does not help; choosing a period does.
- Decimals sent to integer fields are truncated.
- A repair can hold several original quotes pending at the same time.

## Security round (2026-12-22)
Scanners ran locally on clean copies of both repositories. Production was only read: two header requests and one anonymous request for the API document (403).
- **Libraries:** Trivy found known vulnerabilities in Tomcat, Spring, Jackson, the PostgreSQL driver and others. Spring Boot 4.0.6 → 4.0.11 and Jackson 2 2.22.1 → 2.22.4 leave none in the packaged application. In the web, `npm audit fix` leaves none in production libraries; Vitest 3 and jsdom keep alerts whose fix is a new major version. They only run on development and CI machines.
- **Secrets (Gitleaks, whole history):** 32 matches: test values, document examples and false positives. Two public values must not be in use in production: `DEVICE_CREDENTIALS_ENCRYPTION_KEY` in `src/test/resources/application.properties` and the `jwt.secret` example in `mvgr_readme.md`. The owner has to compare them.
- **Code (Semgrep):** no findings in application code. GitHub Actions are referenced by tag instead of commit.
- **ZAP active scan (local, signed in, 107 operations, about 25,800 requests per run):** found one defect: a nameless query parameter (`?=`) answered 500 in listings; it now answers 400. The last run had no 500. The only 502 is Mercado Pago, which is off locally. It covers one role and example identifiers; isolation and roles rest on the tests above.
- **API documentation** is off unless `API_DOCS_ENABLED=true`. **Dependabot** opens grouped monthly updates; its security alerts are a repository setting, still off.
- An error for a request that only accepts an image answers an empty 403. The web never sends such requests.

## Publication (2026-12-22)
- Backend `a5504f1` was pushed to `main`; CI passed, but the Railway deploy failed after 6 minutes and the previous version kept serving.
- Cause: `PHOTOS_PRIVATE_ENABLED=true` in Railway without the R2 variables. The same image reproduced it locally, and the deploy with only the fix (`61fcd9b`) succeeded in 55 s.
- The application now starts with photos off when all four R2 variables are missing. An incomplete configuration still stops the start.

- Web `e72d7e2` was published after the backend. Production answers 413 to a 20 KB login body, which only the new version does.

## Dependabot review (2026-12-22)
None of the 12 requests was merged. The GitHub actions are updated in local branches, so their requests close by themselves once published.
- **Wait, its own task:** Spring Boot 4.2 (its request fails: Jackson 2 no longer writes dates where our filters use it), the web group of 20 (the new React lint rules find 8 errors), Apache POI 6, `@hookform/resolvers` 7, `globals` 17.
- **Refuse:** Java 25 and Maven with Java 27. The Java version is chosen by hand, the same for building and running.

## Next step
The owner compares the two public example keys with Railway and creates the R2 bucket. Review the Dependabot requests one by one.
