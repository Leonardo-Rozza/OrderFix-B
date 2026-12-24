# Product report (Números > Productos)

Status: Published 2026-12-24 with the owner's yes (backend `ce8d95f`, web `890b434`, CI green in both; the backend image build was run again because Maven Central answered 429).
Branches: `feat/reporte-productos` in both repos, on top of `feat/ventas-mostrador` (published with it).

## Problem and outcome

The workshop now records what it sells and which parts it uses, but nothing tells it what sells most, what sells
least, what to buy again and by when. Outcome: a report on a computer screen, filtered by dates, product and category,
plus a short summary the owner sends to the workshop's own WhatsApp.

## What the others do (read on 2026-12-24)

- Yo Facturo, Control Comercio (Argentina): best sellers, products not sold, rotation by category. Restocking is an
  alert on a fixed minimum. https://yo-facturo.com/control-de-stock/ https://apps.apple.com/us/app/id1532091877
- RepairDesk: quantity to order = reorder level - on hand.
  https://help.repairdesk.co/portal/en/kb/articles/low-stock-report
- Shopify: days of inventory remaining = stock / average sold per day over the last 28 days. Low activity gives N/A.
  https://help.shopify.com/en/manual/reports-and-analytics/shopify-reports/report-types/inventory-reports
- Not found in the local ones: a purchase date worked out from the speed of sale, parts used in repairs counted
  together with sales, or a WhatsApp summary.
- WhatsApp: a `wa.me` link with text is free. Automatic messages through the API are charged per delivered template.
  https://faq.whatsapp.com/5913398998672934 https://developers.facebook.com/docs/whatsapp/pricing

## Decisions

- A third tab in Números, "Productos", ADMIN only like Ganancias. It shares the period of the other two.
- Sales figures are counter sales that were not voided. Parts used in repairs are a separate figure: their price
  belongs to the repair, so they are never added to what was sold.
- Compared with the previous period: a period inside one month against the same days of the month before; any other
  range against the days right before it.
- What to buy again looks at the last 60 days, whatever the period on screen, and says so. Speed = units that left the
  stock (sales and repairs, minus returns) / days with stock. Days without stock do not count, or a product that ran
  out would look slow. The divisor is never under 14 days, so one good day does not become a trend.
- An estimate needs 14 days of history and 3 units. Without them there is no date: the screen says how many are
  waiting. A product at its minimum is listed anyway.
- Buy date = the day the stock reaches the minimum, minus the days the supplier takes (3, 7, 15 or 30; 7 by default).
  Quantity = what 30 days need, plus what is missing to reach the minimum and the wait.
- Stock history starts on 2026-12-16 (V53 in production); counter sales, with the first sale of the workshop.
- Category is one optional text per article. A name that differs only in case or accents takes the existing spelling.
  Articles can be put in a category in bulk. An old web page that does not send the field keeps the stored one.
- WhatsApp: the person sees the text, and it opens in their WhatsApp to the workshop's number. The profit is left out
  unless they tick it: employees may read that phone. No automatic sending.

## Tasks

- [x] P1 Backend: category (V67, article, list, bulk, Excel, ZIP)
- [x] P2 Backend: product report of a period
- [x] P3 Backend: what to buy again and what does not move
- [x] P4 Web: category in the article form and in bulk
- [x] P5 Web: Productos tab with filters, figures, charts and lists
- [x] P6 Web: WhatsApp summary
- [x] P7 Full checks in both repos, computer and phone walkthrough, docs
- [x] P8 Audit of the numbers (owner, 2026-12-24: "no mostrar un dato que no esté respaldado"). Found, reading the code:
  - Compared with a period in which the workshop did not record sales yet, the percentage is false. Voided sales also
    counted as the start of the history.
  - A period in progress was compared with whole days: on day 2 at 9 am it always looked like a fall.
  - The average per weekday counted today and the days before the first sale as days without sales.
  - The quantity to buy added sales that cannot happen: with no stock, nothing is sold while the supplier delivers.
  - One single big sale was enough for a date. Now it takes units out on 3 different days.
  - "Does not move" asked how old the article was, not how long it had been in stock.
  - "Sin categoría" in the chart left loose items out, but its filter brought them in.
  - Percentages over a handful of sales, and profit rankings with half the costs missing, looked like facts.
- [x] P9 "Comprá ya" becomes a recommendation with a priority: the decision is the workshop's
- [x] P10 WhatsApp: no preview. It asks, naming the month, and opens the chat with 3 to 5 figures
- [x] P11 "Cómo se calculan estos números" on the screen, and the clause in the draft terms
  Commits: backend `375a740`, `dc887a6`, `1f806b2`; web `5b7aa86`, `3d3fd89`, `69407e7`.
  Accepted decisions: high priority = at its minimum or the date to order is today or past, medium = within 7 days,
  low = later, up to 30 days. Percentages need 10 sales in both periods; the weekday average needs 21 whole days.
  Gotcha: `REPEATABLE_READ` on a read-only transaction is rejected by `WorkshopClosureGate` (503), and only on
  PostgreSQL. Seen in the walkthrough, not by the H2 tests; `ReporteCuadraPostgresIT` covers it now.
- [x] P12 Test that adds everything up by another path, full checks, walkthrough

TDD on. Runners: `./mvnw test`, `./mvnw clean verify`, `npx vitest run`, `scripts/e2e-docker.sh`.
Native review is off clone-local in both repos. Delivery: one batch with Ventas, after the owner's yes.

## Evidence

- P1: backend `02dfd7f`, and `a9862b4` for `?sinCategoria=true`. 7 flow tests, red first.
- P2, P3: backend `1cc6e0f`. 11 period, 11 restock and 7 flow tests; the queries also run on PostgreSQL
  (`PostgresMigrationIT`, 11 tests). The red run of the calculator was a compile failure: the classes did not exist.
- P4: web `55af793`. Category in the form, and "Organizar categorías" for many at once.
- P5, P6: web `dd33c63`. 18 tests of the calculations and the message, 13 of the screen.

- P7: backend `clean verify` 2690 unit + 913 integration, 0 failures, 10 skipped; `-Pit-heavy` 39. Web `fa53b09`:
  Vitest 2981, browser 302, release script 46, types, lint and build. The first browser run had 18 failures, all in the
  tests: no mock for `/inventario/categorias`, a count of two tabs, and a session expired at the fixed time.
- Walkthrough with sample sales on computer (dark and light) and at 390 px. Polished there: `5d9f829`, `59fb5cc`.
- Not checked: a real iPhone, and whether WhatsApp opens the chat with your own number from the `wa.me` link.

- P8 to P12: `ReporteCuadraTests` makes 120 random sales and adds them up apart: report, filters, Ganancias and Cobros
  match to the cent, on H2 and on PostgreSQL. Backend `clean verify` 2697 unit + 914 integration, 0 failures, 10 skipped;
  `-Pit-heavy` 39. Web Vitest 2992, release script 46, types, lint, build. Browser: 301 of 302; the one failure looked
  for the old name of a button, fixed in `890b434`, and the report specs pass (7). The whole browser run was not repeated:
  only that spec changed after it.
- Walkthrough on PostgreSQL with sample sales: both periods checked against plain SQL.
- Not checked: a real iPhone, and whether WhatsApp opens the chat with your own number.

## Next step

Ask the owner before publishing with Ventas. Then, on its own branch: ask for the unit cost when stock comes in
(accepted by the owner 2026-12-24: optional, starts from the last cost, admin only). An Excel import of articles is
being evaluated; open question: only name and cost, or also stock and sale price.
