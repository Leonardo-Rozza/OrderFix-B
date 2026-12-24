# Articles from an Excel file, and the cost when stock comes in

Status: published 2026-12-24 with the owner's yes (backend `a1233fe`, web `4c95d68`, CI green in both; the web one on its second attempt).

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
- The suggested price only raises a sale price, never lowers it: with the answer remembered, a workshop that sells above
  its markup would lose margin without seeing it. A price written in the file is used as it is.
- Only the owner of the workshop (the one ADMIN) changes a sale price; the server refuses it from an employee, in the
  article form too. A price never changes without being shown first: how much, in percent, and the button says it.
- A cost or price of zero means "not known", because a cost of zero would make up a profit.
- Repeated, archived or ambiguous articles and numbers that cannot be read are left out, with the row and the reason.
- `.xlsx` only, 1 MB, 2000 rows. The three steps read the same file on the server; no rows travel back from the browser.
- PRO (inventory) and admin only.
- Real lists are messy (owner, 2026-12-24: test it with broken files, not with ones that will work):
  - A cell is read as the person sees it: a date is a date (Excel turns "10.5" into 10 May, which would be a cost of
    $ 46.152), a US$ format is dollars, a boolean is not $ 1.
  - Dollars and pesos in the same column are not mixed: the row says which one it has.
  - "TOTAL", "Subtotal…" and "-----" are not articles. A row with only a name starts unticked.
  - Brand and model columns are proposed to complete the name; without them "Módulo" would be repeated 30 times.
  - In pesos "1,500" is 1500. In dollars or stock it is refused. "12 unid." is 12, "agotado" is 0.
  - With many problems the screen sums them up by reason and says what can be fixed there.

## Tasks

- [x] E1 Backend: cost and price in the stock adjustment
- [x] E2 Backend: read the file, propose columns, review and import
- [x] E3 Web: cost when stock comes in
- [x] E4 Web: import screen, template to download, texts of the module
- [x] E5 Full checks, walkthrough on PostgreSQL, docs

## Evidence

- E1 `0343709`; E2 `3920a04`; messy files `0b13e3c`. Web: E3 and E4 in two commits, then `bd4357b`.
- 26 broken or messy files against the local app on PostgreSQL: cut, renamed, encrypted, with no sheets, external entity,
  200 rows with almost none usable, titles in row 20, split names. A unit test damages a file in about 3,000 ways: it is read or refused,
  never an unexpected error. 2,000 rows stored in 2.2 s; the same file again changes nothing.

TDD on. Runners: `./mvnw test`, `./mvnw clean verify`, `npx vitest run`, `scripts/e2e-docker.sh`.
Native review is off clone-local in both repos. Publishing needs the owner's yes.

Out of scope: `.xls` and CSV, purchase records (they belong to Salidas), an average cost per unit bought, bulk price rise.

Final run with the price rules (only raises, owner only, percentage shown), 2026-12-24:
- Backend: 2,772 unit, 925 integration (10 skipped, they need a special property), 39 heavy; 0 failures.
- Web: 3,020 unit, eslint, build, 46 release checks, 308 browser tests; 0 failures.
- Seen in the local app at 390 px: restock with +11.9 % and the import review with prices that go up and down.
- Not checked: files saved by real Microsoft Excel or Google Sheets, a real iPhone, the employee form by hand.
- Next step: the owner tries a real file from a workshop or a supplier.
