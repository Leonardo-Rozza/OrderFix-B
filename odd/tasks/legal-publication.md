# Publish the terms and the privacy policy

Status: drafts and placement ready on `feat/legal-publication` (server, docs only) and `feat/legal-placement` (web); nothing published. Asked by the owner on 2026-12-27. It continues L9b of
`odd/tasks/legal-module-replacement.md`.

## Objective
Have a draft the owner can hand over for professional review, and the acceptance working at sign-up and inside the app.

## Current state
The acceptance is already built and live, but hidden: it shows itself when a document is published. Sign-up (email and Google),
login, `/terminos`, `/privacidad`, re-acceptance by existing users and the acceptance history in Cuenta. Texts exist as v1 drafts.

## Constraints
- Never publish without the owner's identity data, the professional review and their yes.
- The texts say only what the application does. No prices in them: the amount is the one shown before paying.
- Published rows are append-only: a correction is a new version, which everybody accepts again.
- TDD on; screenshots and the owner's opinion before the long suites.

## Tasks
- [x] P1 Update both drafts to the current application
- [x] P2 File to hand over, with the questions for the lawyer and the accountant: `docs/legal/v1/para-revisar.md`; the Word file is
      generated into the git-ignored `docs/legal/entrega/`
- [x] P3 Local preview with invented identity data: sign-up, Google step, login, documents, Cuenta, existing users. iPhone size
- [ ] P4 Web: terms first, no repeated links at sign-up, "Términos y privacidad" in Cuenta and in the dialog, link next to the
      contract button. RED 6 failed, GREEN 123 of 9 files, tsc and ESLint clean. Pending: owner's opinion, full vitest, Docker e2e
- [ ] P5 Unlock PIN and pattern are kept in cancelled and abandoned repairs, which can no longer be edited: delete them too,
      existing rows included. Needs the owner's yes (it deletes stored data). Privacy sections 2 and 8 already assume it
- [ ] P6 Publish: Flyway seed with the final texts (blocked: identity data, review, P5, Vercel off, owner's yes)

## Before P6
- Vercel off (from 2026-12-30): the privacy policy no longer names it.
- Contact email variables in the web build; remove `ORDENFIX_RELEASE_GUARD=runtime`.
- Closing an account is done by hand on request: the screen is off and the automatic erasure too
  (`ORDENFIX_CLOSURE_PROFILE_ERASURE_ENABLED`). Somebody has to meet the 7 + 30 days.
- Arrepentimiento and baja buttons, if the lawyer says they apply: before charging.
