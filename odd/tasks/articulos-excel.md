# Articles from an Excel file, and the cost when stock comes in

Status: in progress, 2026-12-24. Branch `feat/articulos-excel` in both repos.

## Problem

Loading 300 articles by hand is the wall between a workshop and the app. And when it buys again, the new cost has to be
typed in another screen, so it is forgotten and the profit is false.

## Outcome (agreed with the owner 2026-12-24)

- Stock in: "¿Cuánto te costó cada uno?", optional, starts from the last cost. Admin only. "Change the sale price too" is
  answered once and remembered, not asked for each article.
- Excel: the workshop uploads the file it has. The app proposes which column is the article, the cost, the stock and the
  sale price; the rest is ignored and it says so. A review shows what is new, what changes and what has a problem and why.
  Nothing is stored before confirming.
- One answer about the sale price for the whole file, remembered too.

## Rules

- Only the name is required. With no sale price in the file, the suggested one (cost plus the workshop's markup) is used.
- An article that exists (same code, or same name ignoring case and accents) is not duplicated: its cost changes, and its
  price only if asked. Its stock is never touched: uploading a file twice cannot double it.
- A cost or price of zero means "not known", because a cost of zero would make up a profit.
- Repeated, archived or ambiguous articles and numbers that cannot be read are left out, with the row and the reason.
- `.xlsx` only, 1 MB, 2000 rows. The three steps read the same file on the server; no rows travel back from the browser.
- PRO (inventory) and admin only.

## Tasks

- [ ] E1 Backend: cost and price in the stock adjustment
- [ ] E2 Backend: read the file, propose columns, review and import
- [ ] E3 Web: cost when stock comes in
- [ ] E4 Web: import screen, template to download, texts of the module
- [ ] E5 Full checks, walkthrough on PostgreSQL, docs

TDD on. Runners: `./mvnw test`, `./mvnw clean verify`, `npx vitest run`, `scripts/e2e-docker.sh`.
Native review is off clone-local in both repos. Publishing needs the owner's yes.

Out of scope: `.xls` and CSV, purchase records (they belong to Salidas), an average cost per unit bought, bulk price rise.
