# Simple quotes and photos saved in the background

Status: published on 2026-12-26 (server `7b20451`, web `3ef9b11`); real iPhone check pending. Authorized by the owner on 2026-12-26 with two iPhone screenshots.
Branches: backend `feat/presupuesto-simple` (on `feat/sentry-servidor`), web `feat/presupuesto-simple-y-fotos` (on `feat/sentry-web`).
TDD on (JUnit through `./mvnw`, Vitest). Native review off in both clones. Delivery: single publication per repository.

## Problem
- Opening "Nuevo presupuesto" on the iPhone opens the "Tipo" list by itself: the dialog focuses its first field.
- A labour line demands a detail that only repeats "mano de obra".
- A workshop that does not want to break the price down cannot send just a total.
- Saving photos keeps the person watching "1 de 5, 2 de 5" with the dialog blocked.

## Decisions
- "Precio total" is the first option of the form and "Con desglose" the second. The customer sees only the total.
- A total is stored as one item of the new kind `SIN_DESGLOSE`, never as labour: the Excel would state something nobody said.
- "Adicional" becomes an optional check box, off by default. No dialog focuses a `<select>` on its own any more.
- Photos go to a queue that lives outside the screens: the dialog closes at once, the photos show immediately, failures are
  told in the order and in every screen, with retry. Nothing says "guardada" before the server confirms.
- Only images. Videos were already rejected by the web and the server; the message now says so.

## Tasks
- [x] T1 Server: item kind `SIN_DESGLOSE` (alone, quantity 1), its label in the Excel, tests. `56acc2c`, 49 focused tests green.
- [x] T2 Web: quote form (total or breakdown, optional labour detail, check box, focus), order detail and customer page.
  Web `9e6877f`, 80 focused tests green.
- [x] T3 Web: photo queue, section, dialogs, notice of failures, message for videos. Web `ba0409e`, 123 focused tests green.
- [x] T4 Full suites of both, browser tests, a look at phone size, mirror and memory.

## Evidence (2026-12-26)
- Server: 2,926 unit, 992 integration (10 skipped, as before), 39 heavy; no failures.
- Web: 1,593 + 1,576 Vitest, tsc, ESLint, build, 47 release checks, 328 browser tests; no failures.
- By hand at 375 px against the real local server: a total of $ 50.000 created, stored as `SIN_DESGLOSE` with labour 0, and the
  customer page shows only the total. The new web against the previous server gets a 400: publish the server first.
- Not checked: a real iPhone, and the photo queue against the real R2.

## Next step
Publish with the Sentry stage, server first, only with the owner's yes.

## Known limits
- Rolling the server back past T1 once a `SIN_DESGLOSE` quote exists breaks reading that quote: fix forward.
- Photos waiting in the phone are lost if the page is closed before they finish; the screen says so.
