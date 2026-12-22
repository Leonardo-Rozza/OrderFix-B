# ZIP data in Excel and small details

## Objective
Make the ZIP backup readable for a workshop owner and close four small details found while testing.

## Problem
- The ZIP carries its data as 17 JSON files: complete, but nobody at a workshop can read them.
- An Excel report that is too large answers "Esperá un momento", as if waiting would help.
- Some whole-number fields accept 2,5 and the API silently stores 2.
- The inflation comparison in Ganancias shows cents in an estimated amount.
- A button on `/precios` wraps to two lines at some widths.

## Scope
- Backend (this repo): final archive only. The encrypted snapshot, its limits and the access rules do not change.
- Web (`mvgr-reparaciones-frontend`, same branch name): messages, number fields, amounts, button and copy about the ZIP.

Out of scope: library upgrades, limits of the exports, names of the photo files.

## Decisions
- One workbook, `datos-del-taller.xlsx`, replaces `datos/*.json`. First sheet lists the contents; empty categories get no sheet.
- Relations are shown with names (customer, device, order number) and keep their IDs in the last columns.
- Built with POI's deferred streaming workbook: no temporary files, as `docs/operations/exports.md` promises for the ZIP.
- `manifest.json` stays as the integrity index; the format becomes `ordenfix-export/2`.
- Too-large report: own code `EXPORTACION_DEMASIADO_GRANDE` (422, no Retry-After). Busy and rate limits keep `EXPORTACION_LIMITE`.
- Decimals in whole-number fields: the API rejects them instead of truncating.

## Tasks
- [x] E1 Workbook in the ZIP, tests, LEEME and `docs/operations/exports.md` (backend)
- [x] E2 Clear error for a report that is too large (backend and web)
- [x] E3 Whole-number fields reject decimals (backend and web)
- [x] E3b Whole-peso amounts: `1500,50` became 150.050; cents are now dropped and the field says so (web, found while doing E3)
- [x] E4 Ganancias amounts without cents (web)
- [x] E5 `/precios` button on one line (web)
- [x] E6 Copy that says JSON: export page, landing, privacy draft (web)
- [x] E8 New look for both Excel files (backend, asked by the owner on 2026-12-22: too basic, and still in the old green)
- [x] E9 Deliver the ZIP when a photo has lost its file (backend)
- [x] E7 Full checks in both repos, open a real ZIP, show it to the owner

## Checks
TDD on (project convention). Runners: `./mvnw test`, `./mvnw clean verify -Pit-heavy`, Vitest, `scripts/e2e-docker.sh`.
Delivery: merged as one batch after the owner's yes; backend first. Native review is off in both clones.

## Evidence (2026-12-22)
- Backend: E3 `7881211`, E2 `ffe7980`, E1 `efea74f`. RED observed for each before the code. Full `./mvnw test`: 2630 passed.
- Web: E4 `b7f83b4`, E3 and E3b `5e4ac07`, E5 `ae9f196`, E2 and E6 `c5ec235` and `a52a5c6`. Vitest 2849 passed; types, lint, build and release guard (46) passed.
- Real local ZIP with the example workshop: READY in 3 s, 110 KB, four files (LEEME, workbook, one photo, manifest); every sheet read back.
- Memory: 200,000 rows written in 3.4 s with a 256 MiB heap; the capacity probe still passes with 768 MiB (numbers in `docs/operations/exports.md`).
- E8: shared palette in `ExcelBrand`; cover with logo, sheets grouped by topic and links both ways; coloured states, `$` amounts, voided payments struck through with a new Estado column, internal numbers in grey. The operating report uses the same colours and `$` instead of ARS.
- E8 measured: 200,000 rows in 4.4 s with a 256 MiB heap, 12.0 MB (before: 3.4 s, 7.7 MB). Every cell is painted because phone previews show nothing where there is no cell.
- E8 seen: both real local files in macOS Quick Look, which draws no strikethrough (covered by tests). Not opened in Microsoft Excel or Google Sheets.
- E8 checks: full `./mvnw test` 2634 passed; capacity probe passed with 768 MiB.

## Decided by the owner on 2026-12-22
- E9: a photo marked as stored whose file no longer exists made the whole ZIP fail every time. Now the ZIP is delivered without it, marked in the workbook, LEEME and manifest. Only a confirmed absence counts: an outage, a missing bucket, a changed file or photos turned off still stop the export and are retried, so existing photos are never left out by accident.
- E9 seen locally: two photos, one with its file lost; READY at the first attempt with the other photo inside. Export and photo suites: 312 passed; full `./mvnw test`: 2635; heavy suite: 39.

## Next step
E1 to E8 published on 2026-12-22 with the owner's yes: backend `5a680ea`, web `a52a5c6`. E9 (backend only) waits for the owner's yes to publish.
