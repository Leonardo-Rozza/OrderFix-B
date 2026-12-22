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
- [ ] E1 Workbook in the ZIP, tests, LEEME and `docs/operations/exports.md` (backend)
- [ ] E2 Clear error for a report that is too large (backend and web)
- [ ] E3 Whole-number fields reject decimals (backend and web)
- [ ] E4 Ganancias amounts without cents (web)
- [ ] E5 `/precios` button on one line (web)
- [ ] E6 Copy that says JSON: export page, landing, privacy draft (web)
- [ ] E7 Full checks in both repos, open a real ZIP, show it to the owner

## Checks
TDD on (project convention). Runners: `./mvnw test`, `./mvnw clean verify -Pit-heavy`, Vitest, `scripts/e2e-docker.sh`.
Delivery: merged as one batch after the owner's yes; backend first. Native review is off in both clones.

## Evidence

## Next step
E1.
