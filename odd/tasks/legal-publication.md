# Publish the terms and the privacy policy

Status: version 1.0 live since 2026-12-27, server `a357847` and web `173fb88`. P7 is open: the reviewed version 1.1, before charging.
Asked by the owner on 2026-12-27. It continues L9b of `odd/tasks/legal-module-replacement.md`.

Decision of 2026-12-27 (owner): publish now with our own wording, before the professional review, because nobody can pay yet. The
reviewed text comes later as a new version, which everybody accepts again.

## Objective
Have a draft the owner can hand over for professional review, and the acceptance working at sign-up and inside the app.

## Current state
The acceptance is already built and live, but hidden: it shows itself when a document is published. Sign-up (email and Google),
login, `/terminos`, `/privacidad`, re-acceptance by existing users and the acceptance history in Cuenta. Texts exist as v1 drafts.

## Constraints
- Never invent identity data: version 1.0 says that name, CUIT and address are published before PRO can be contracted.
- Publishing needs the owner's yes; the deletion of stored PIN and patterns is confirmed by them apart.
- The texts say only what the application does. No prices in them: the amount is the one shown before paying.
- Published rows are append-only: a correction is a new version, which everybody accepts again.
- TDD on; screenshots and the owner's opinion before the long suites.

## Tasks
- [x] P1 Update both drafts to the current application
- [x] P2 File to hand over, with the questions for the lawyer and the accountant: `docs/legal/v1/para-revisar.md`; the Word file is
      generated into the git-ignored `docs/legal/entrega/`
- [x] P3 Local preview with invented identity data: sign-up, Google step, login, documents, Cuenta, existing users. iPhone size
- [x] P4 Web (`173fb88`): terms first, no repeated links at sign-up, "Términos y privacidad" in Cuenta and in the dialog, link next
      to the contract button. RED 6 failed, GREEN 123 of 9 files; full run 3,171 Vitest, 329 Docker e2e, 47 release guard, build
- [x] P5 Unlock PIN and pattern are deleted when a repair is cancelled or abandoned too. RED 2 failed, GREEN 12 of 3 classes
      (`f97654a`). V71 clears the rows already closed: it cannot be undone
- [x] P6 Publish. V72 seeds terms and privacy 1.0 (`253610f`); the published text is the one in that migration, and `docs/legal/v1`
      stays as the draft under review. `PublicacionLegalMigrationIT` covers both migrations. The owner
      created the mailbox `contacto@orden-fix.com.ar` (Cloudflare Email Routing), received a test email, and confirmed the publication
      with the deletion. Live: both documents served, checkbox at sign-up, `/terminos`, `/privacidad`, contact in the Cuenta bundle.
      Not checked in production: a complete sign-up and the dialog of an existing user
      Checks at `313218b`: 2,946 unit, 996 integration (10 skipped), local database migrated from V70 to V72 with sign-up,
      Google step, documents, existing user, Cuenta and Plan on an iPhone size
- [ ] P7 Version 1.1 with the review, the identity data and the jurisdiction, and without Vercel. Before charging

## Differences between version 1.0 and the draft under review
Section 1 of both texts (no identity data, launch stage), "PRO cannot be contracted yet" in section 5, the courts "that correspond by
law" instead of a city, and Vercel in the list of providers while it is still on.

## Before charging
- P7 published.
- Remove `ORDENFIX_RELEASE_GUARD=runtime`.
- Closing an account is done by hand on request: the screen is off and the automatic erasure too
  (`ORDENFIX_CLOSURE_PROFILE_ERASURE_ENABLED`). Somebody has to meet the 7 + 30 days.
- Arrepentimiento and baja buttons, if the lawyer says they apply.
