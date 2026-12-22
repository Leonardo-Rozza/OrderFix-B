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
- Swagger is readable by any signed-in user; consider turning it off in production.
- Decimals sent to integer fields are truncated.
- A repair can hold several original quotes pending at the same time.

## Next step
Publish with the photo storage after the owner's approval.
