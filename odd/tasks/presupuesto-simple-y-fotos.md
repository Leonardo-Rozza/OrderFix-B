# Simple quotes and photos saved in the background

Status: in progress. Authorized by the owner on 2026-12-26 with two iPhone screenshots. Publishing needs its own yes.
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
- [ ] T1 Server: item kind `SIN_DESGLOSE` (alone, quantity 1), its label in the Excel, tests.
- [ ] T2 Web: quote form (total or breakdown, optional labour detail, check box, focus), order detail and customer page.
- [ ] T3 Web: photo queue, section, dialogs, notice of failures, message for videos.
- [ ] T4 Full suites of both, browser tests, a look at phone size, mirror and memory.

## Known limits
- Rolling the server back past T1 once a `SIN_DESGLOSE` quote exists breaks reading that quote: fix forward.
- Photos waiting in the phone are lost if the page is closed before they finish; the screen says so.
